/*
 * Copyright (c) 2026 Evolveum and contributors
 *
 * This work is licensed under European Union Public License v1.2. See LICENSE file for details.
 */

package com.evolveum.polygon.agent.agentregistry;

import java.util.Map;
import java.util.Set;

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
 * Creates an entry in the catalog: an agent, which is how an agent gets approved, a prompt, a skill or a remote MCP
 * server.
 *
 * <p>Java is used because the YAML create endpoint builds the body only from the attributes. The registry needs the
 * constant {@code apiVersion} and {@code kind} and references written as objects. {@code POST /v0/apply} also answers
 * with HTTP 200 when the entry is rejected, so the status of the result has to be checked.</p>
 *
 * <p>Apply is an upsert and would overwrite an entry with the same name. The connector therefore reads the entry
 * first and refuses to create it when it exists.</p>
 */
final class CatalogCreate implements ObjectCreateOperation {

    private final RestConnectorContext context;
    private final CatalogKind kind;

    CatalogCreate(RestConnectorContext context, CatalogKind kind) {
        this.context = context;
        this.kind = kind;
    }

    @Override
    public ConnectorObject create(Set<Attribute> attributes, OperationOptions options) {
        var values = new CreateAttributes(attributes, kind.creatable());
        var name = Requests.requireName(values.required("name"), "name");
        for (var attribute : kind.required()) {
            values.required(attribute);
        }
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
        var spec = document.putObject("spec");
        for (var field : kind.fields()) {
            switch (field.type()) {
                case TEXT -> {
                    var value = values.optional(field.attribute());
                    if (value != null) {
                        CatalogKind.put(spec, field.path(), Requests.JSON.getNodeFactory().stringNode(value));
                    }
                }
                case REFERENCE -> {
                    var value = values.optional(field.attribute());
                    if (value != null) {
                        CatalogKind.put(spec, field.path(), CatalogKind.reference(field.referencedKind(), value));
                    }
                }
                case REFERENCES -> {
                    var names = values.multi(field.attribute());
                    if (!names.isEmpty()) {
                        var list = Requests.JSON.createArrayNode();
                        names.forEach(value -> list.add(CatalogKind.reference(field.referencedKind(), value)));
                        CatalogKind.put(spec, field.path(), list);
                    }
                }
            }
        }
        return document;
    }
}
