/*
 * Copyright (c) 2026 Evolveum and contributors
 *
 * This work is licensed under European Union Public License v1.2. See LICENSE file for details.
 */

package com.evolveum.polygon.agent.agentregistry;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import com.evolveum.polygon.conndev.spi.ObjectUpdateOperation;
import com.evolveum.polygon.scimrest.groovy.api.HttpMethod;
import com.evolveum.polygon.scimrest.groovy.connector.RestConnectorContext;
import com.evolveum.polygon.scimrest.impl.rest.HttpStatusMapper.OperationKind;
import org.identityconnectors.framework.common.exceptions.ConnectorException;
import org.identityconnectors.framework.common.exceptions.InvalidAttributeValueException;
import org.identityconnectors.framework.common.exceptions.UnknownUidException;
import org.identityconnectors.framework.common.objects.AttributeDelta;
import org.identityconnectors.framework.common.objects.OperationOptions;
import org.identityconnectors.framework.common.objects.Uid;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Changes an entry of the catalog: an agent, a prompt, a skill or a remote MCP server.
 *
 * <p>{@code POST /v0/apply} replaces the whole {@code spec} of an entry. An apply without a field removes the field
 * (checked on 2026-12-21). The connector therefore reads the entry, applies the deltas to its {@code spec} and sends
 * the whole {@code spec} back. Fields that the connector does not map, for example the package source of an MCP
 * server or other fields of a reference, stay as they were read.</p>
 *
 * <p>Apply answers {@code configured} for a change and {@code unchanged} when nothing changed. The entry keeps its
 * UID and the tag {@code latest}, apply does not add a tag. The API has no version check, so a change of another
 * client between the read and the apply is overwritten.</p>
 */
final class CatalogUpdate implements ObjectUpdateOperation {

    private final RestConnectorContext context;
    private final CatalogKind kind;

    CatalogUpdate(RestConnectorContext context, CatalogKind kind) {
        this.context = context;
        this.kind = kind;
    }

    @Override
    public Set<AttributeDelta> updateDelta(Uid uid, Set<AttributeDelta> modifications, OperationOptions options) {
        var name = uid.getUidValue();
        var label = kind.kind() + " " + name;
        var deltas = new UpdateDeltas(modifications, kind.updatable(), name);
        if (deltas.isEmpty()) {
            return Set.of();
        }
        if (!Requests.isName(name)) {
            throw new UnknownUidException(label + " is not in the catalog");
        }

        var current = Requests.send(context, HttpMethod.GET, kind.path(), Map.of("name", name), null);
        if (current.status() == 404) {
            throw new UnknownUidException(label + " is not in the catalog");
        }
        if (!current.ok()) {
            throw Requests.failure(current, OperationKind.GET, name);
        }
        var read = current.json().path("spec");
        var spec = read.isObject() ? (ObjectNode) read.deepCopy() : Requests.JSON.createObjectNode();
        for (var field : kind.fields()) {
            if (deltas.changes(field.attribute())) {
                apply(spec, field, deltas);
            }
        }
        for (var attribute : kind.required()) {
            if (CatalogKind.at(spec, kind.field(attribute).path()).stringValue(null) == null) {
                throw new InvalidAttributeValueException("Attribute " + attribute + " of " + label
                        + " cannot be removed");
            }
        }

        var document = Requests.JSON.createObjectNode();
        document.put("apiVersion", "ar.dev/v1alpha1");
        document.put("kind", kind.kind());
        document.putObject("metadata").put("name", name);
        document.set("spec", spec);
        var response = Requests.send(context, HttpMethod.POST, "/v0/apply", Map.of(),
                Requests.JSON.writeValueAsBytes(document));
        if (!response.ok()) {
            throw Requests.failure(response, OperationKind.UPDATE, name);
        }
        var result = response.json().path("results").path(0);
        var status = result.path("status").stringValue(null);
        switch (status == null ? "" : status) {
            // created: another client deleted the entry after the read, and the apply wrote it again. The entry
            // then has the values that midPoint asked for, so this is a success too.
            case "configured", "unchanged", "created" -> {
                return Set.of();
            }
            case "failed" -> throw new InvalidAttributeValueException(
                    "The catalog rejected the change of " + label + ": "
                            + result.path("error").stringValue("no reason given"));
            default -> throw new ConnectorException("Unexpected answer of " + response.uri() + " for " + label
                    + ": status " + status);
        }
    }

    private static void apply(ObjectNode spec, CatalogKind.Field field, UpdateDeltas deltas) {
        var node = CatalogKind.at(spec, field.path());
        switch (field.type()) {
            case TEXT -> {
                var value = deltas.single(field.attribute(), node.stringValue(null));
                if (value == null) {
                    CatalogKind.remove(spec, field.path());
                } else {
                    CatalogKind.put(spec, field.path(), Requests.JSON.getNodeFactory().stringNode(value));
                }
            }
            case REFERENCE -> {
                var currentName = node.path("name").stringValue(null);
                var value = deltas.single(field.attribute(), currentName);
                if (value == null) {
                    CatalogKind.remove(spec, field.path());
                } else if (!Objects.equals(value, currentName)) {
                    CatalogKind.put(spec, field.path(), CatalogKind.reference(field.referencedKind(), value));
                }
            }
            case REFERENCES -> {
                var names = node.valueStream().map(reference -> reference.path("name").stringValue(null))
                        .filter(Objects::nonNull).toList();
                var values = deltas.multi(field.attribute(), names);
                if (values.isEmpty()) {
                    CatalogKind.remove(spec, field.path());
                } else {
                    CatalogKind.put(spec, field.path(), references(node, field.referencedKind(), values));
                }
            }
        }
    }

    /** The new list of references. A reference that stays is copied as read, with every field it has. */
    private static ArrayNode references(JsonNode current, String referencedKind, List<String> names) {
        var list = Requests.JSON.createArrayNode();
        for (var name : names) {
            var kept = current.valueStream()
                    .filter(reference -> name.equals(reference.path("name").stringValue(null)))
                    .findFirst();
            list.add(kept.map(JsonNode::deepCopy).orElseGet(() -> CatalogKind.reference(referencedKind, name)));
        }
        return list;
    }
}
