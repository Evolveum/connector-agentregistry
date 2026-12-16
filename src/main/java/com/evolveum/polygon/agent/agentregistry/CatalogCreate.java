/*
 * Copyright (c) 2026 Evolveum and contributors
 *
 * This work is licensed under European Union Public License v1.2. See LICENSE file for details.
 */

package com.evolveum.polygon.agent.agentregistry;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;

import com.evolveum.polygon.conndev.spi.ObjectCreateOperation;
import com.evolveum.polygon.scimrest.groovy.api.HttpMethod;
import com.evolveum.polygon.scimrest.groovy.connector.RestConnectorContext;
import com.evolveum.polygon.scimrest.impl.rest.HttpStatusMapper.OperationKind;
import org.identityconnectors.framework.common.exceptions.AlreadyExistsException;
import org.identityconnectors.framework.common.exceptions.ConnectorException;
import org.identityconnectors.framework.common.exceptions.InvalidAttributeValueException;
import org.identityconnectors.framework.common.objects.Attribute;
import org.identityconnectors.framework.common.objects.ConnectorObject;
import org.identityconnectors.framework.common.objects.ConnectorObjectBuilder;
import org.identityconnectors.framework.common.objects.ObjectClass;
import org.identityconnectors.framework.common.objects.OperationOptions;
import tools.jackson.databind.node.ObjectNode;

/**
 * Creates an entry in the catalog: an agent, which is how an agent gets approved, a prompt or a skill.
 *
 * <p>Java is used because the YAML create endpoint builds the body only from the attributes. The registry needs the
 * constant {@code apiVersion} and {@code kind} and references written as objects. {@code POST /v0/apply} also answers
 * with HTTP 200 when the entry is rejected, so the status of the result has to be checked.</p>
 *
 * <p>Apply is an upsert and would overwrite an entry with the same name. The connector therefore reads the entry
 * first and refuses to create it when it exists.</p>
 */
final class CatalogCreate implements ObjectCreateOperation {

    /**
     * What differs between the kinds of entries: the object class, the kind in the document, the API path of one
     * entry, the attributes that can be set and how they are written into {@code spec}.
     */
    record Kind(String objectClass, String kind, String path, Set<String> creatable,
            BiConsumer<ObjectNode, CreateAttributes> spec) {
    }

    /** Writable kinds by object class. McpServer and Deployment are not here, so they stay read-only. */
    static final Map<String, Kind> KINDS = Map.of(
            "Agent", new Kind("Agent", "Agent", "/v0/agents/{name}",
                    Set.of("name", "title", "description", "instructions", "mcpServers", "skills"),
                    CatalogCreate::agentSpec),
            "Prompt", new Kind("Prompt", "Prompt", "/v0/prompts/{name}",
                    Set.of("name", "description", "content"),
                    CatalogCreate::promptSpec),
            "Skill", new Kind("Skill", "Skill", "/v0/skills/{name}",
                    Set.of("name", "title", "description", "repositoryUrl", "repositoryBranch", "repositoryCommit",
                            "repositorySubfolder"),
                    CatalogCreate::skillSpec));

    private final RestConnectorContext context;
    private final Kind kind;

    CatalogCreate(RestConnectorContext context, Kind kind) {
        this.context = context;
        this.kind = kind;
    }

    @Override
    public ConnectorObject create(Set<Attribute> attributes, OperationOptions options) {
        var values = new CreateAttributes(attributes, kind.creatable());
        var name = Requests.requireName(values.required("name"), "name");
        var label = kind.kind() + " " + name;

        var existing = Requests.send(context, HttpMethod.GET, kind.path(), Map.of("name", name), null);
        if (existing.ok()) {
            throw new AlreadyExistsException(label + " is already in the catalog");
        }
        if (existing.status() != 404) {
            throw Requests.failure(existing, OperationKind.GET, name);
        }

        var response = Requests.send(context, HttpMethod.POST, "/v0/apply", Map.of(),
                Requests.JSON.writeValueAsBytes(document(name, values)));
        if (!response.ok()) {
            throw Requests.failure(response, OperationKind.CREATE, name);
        }
        var result = response.json().path("results").path(0);
        var status = result.path("status").stringValue(null);
        switch (status == null ? "" : status) {
            case "created" -> {
                return new ConnectorObjectBuilder()
                        .setObjectClass(new ObjectClass(kind.objectClass()))
                        .setUid(name)
                        .setName(name)
                        .build();
            }
            case "failed" -> throw new InvalidAttributeValueException(
                    "The catalog rejected " + label + ": " + result.path("error").stringValue("no reason given"));
            // Another client created the entry between the check and the apply, and the apply changed it.
            case "configured", "unchanged" -> throw new AlreadyExistsException(
                    label + " was created by another client at the same time");
            default -> throw new ConnectorException("Unexpected answer of " + response.uri() + " for " + label
                    + ": status " + status);
        }
    }

    private ObjectNode document(String name, CreateAttributes values) {
        var document = Requests.JSON.createObjectNode();
        document.put("apiVersion", "ar.dev/v1alpha1");
        document.put("kind", kind.kind());
        document.putObject("metadata").put("name", name);
        kind.spec().accept(document.putObject("spec"), values);
        return document;
    }

    private static void agentSpec(ObjectNode spec, CreateAttributes values) {
        copy(spec, values, "title", "title");
        copy(spec, values, "description", "description");
        var instructions = values.optional("instructions");
        if (instructions != null) {
            spec.putObject("instructions").put("kind", "Prompt").put("name", instructions);
        }
        references(spec, "mcpServers", "MCPServer", values.multi("mcpServers"));
        references(spec, "skills", "Skill", values.multi("skills"));
    }

    private static void promptSpec(ObjectNode spec, CreateAttributes values) {
        copy(spec, values, "description", "description");
        copy(spec, values, "content", "content");
    }

    private static void skillSpec(ObjectNode spec, CreateAttributes values) {
        copy(spec, values, "title", "title");
        copy(spec, values, "description", "description");
        var repository = Requests.JSON.createObjectNode();
        copy(repository, values, "repositoryUrl", "url");
        copy(repository, values, "repositoryBranch", "branch");
        copy(repository, values, "repositoryCommit", "commit");
        copy(repository, values, "repositorySubfolder", "subfolder");
        if (!repository.isEmpty()) {
            spec.putObject("source").set("repository", repository);
        }
    }

    private static void copy(ObjectNode target, CreateAttributes values, String attribute, String field) {
        var value = values.optional(attribute);
        if (value != null) {
            target.put(field, value);
        }
    }

    private static void references(ObjectNode spec, String field, String kind, List<String> names) {
        if (!names.isEmpty()) {
            var list = spec.putArray(field);
            for (var name : names) {
                list.addObject().put("kind", kind).put("name", name);
            }
        }
    }
}
