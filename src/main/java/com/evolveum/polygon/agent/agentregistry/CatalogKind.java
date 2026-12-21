/*
 * Copyright (c) 2026 Evolveum and contributors
 *
 * This work is licensed under European Union Public License v1.2. See LICENSE file for details.
 */

package com.evolveum.polygon.agent.agentregistry;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * What differs between the kinds of catalog entries that the connector writes: the object class, the kind in the
 * document, the API path of one entry, the attributes that a create needs and the place of each attribute in
 * {@code spec}.
 *
 * <p>Create and update use the same table, so both write an attribute to the same place. Deployment is not here, so
 * it stays read-only. A deployment is the running agent or MCP server, and the registry finds it by itself.</p>
 *
 * @param objectClass the ConnId object class
 * @param kind the kind in the document of {@code POST /v0/apply}
 * @param path the API path of one entry, with the path parameter {@code name}
 * @param required attributes that a create needs in addition to the name
 * @param fields the attributes that can be written and their place in {@code spec}
 */
record CatalogKind(String objectClass, String kind, String path, Set<String> required, List<Field> fields) {

    /** How an attribute is written into {@code spec}. */
    enum Type {
        /** A string. */
        TEXT,
        /** One reference to another entry, an object with {@code kind} and {@code name}. */
        REFERENCE,
        /** A list of references to other entries. */
        REFERENCES
    }

    /**
     * One attribute and its place in {@code spec}.
     *
     * @param attribute the attribute of the object class
     * @param type how the value is written
     * @param referencedKind the kind of the entries that a reference points to, null for text
     * @param path the field names from {@code spec} down to the value
     */
    record Field(String attribute, Type type, String referencedKind, List<String> path) {
    }

    /** Writable kinds by object class. */
    static final Map<String, CatalogKind> KINDS = Map.of(
            "Agent", new CatalogKind("Agent", "Agent", "/v0/agents/{name}", Set.of(), List.of(
                    text("title", "title"),
                    text("description", "description"),
                    new Field("instructions", Type.REFERENCE, "Prompt", List.of("instructions")),
                    new Field("mcpServers", Type.REFERENCES, "MCPServer", List.of("mcpServers")),
                    new Field("skills", Type.REFERENCES, "Skill", List.of("skills")))),
            "Prompt", new CatalogKind("Prompt", "Prompt", "/v0/prompts/{name}", Set.of(), List.of(
                    text("description", "description"),
                    text("content", "content"))),
            "Skill", new CatalogKind("Skill", "Skill", "/v0/skills/{name}", Set.of(), List.of(
                    text("title", "title"),
                    text("description", "description"),
                    text("repositoryUrl", "source", "repository", "url"),
                    text("repositoryBranch", "source", "repository", "branch"),
                    text("repositoryCommit", "source", "repository", "commit"),
                    text("repositorySubfolder", "source", "repository", "subfolder"))),
            // The connector writes only remote MCP servers. A remote server needs both transport and url
            // (MCPRemote in the OpenAPI document of the registry).
            "McpServer", new CatalogKind("McpServer", "MCPServer", "/v0/mcpservers/{name}", Set.of("transport", "url"),
                    List.of(
                            text("title", "title"),
                            text("description", "description"),
                            text("transport", "remote", "type"),
                            text("url", "remote", "url"))));

    /** The attributes that can be changed: every attribute of the table. The name is part of the UID. */
    Set<String> updatable() {
        return fields.stream().map(Field::attribute).collect(Collectors.toUnmodifiableSet());
    }

    /** The attributes that can be set on create: the name and every attribute of the table. */
    Set<String> creatable() {
        var creatable = new HashSet<>(updatable());
        creatable.add("name");
        return Set.copyOf(creatable);
    }

    /** The field of an attribute, or null. */
    Field field(String attribute) {
        return fields.stream().filter(field -> field.attribute().equals(attribute)).findFirst().orElse(null);
    }

    /** The node at the path, or a missing node. */
    static JsonNode at(ObjectNode spec, List<String> path) {
        JsonNode node = spec;
        for (var name : path) {
            node = node.path(name);
        }
        return node;
    }

    /** Puts the value at the path and creates the objects on the way. */
    static void put(ObjectNode spec, List<String> path, JsonNode value) {
        var parent = spec;
        for (var name : path.subList(0, path.size() - 1)) {
            var next = parent.path(name);
            parent = next.isObject() ? (ObjectNode) next : parent.putObject(name);
        }
        parent.set(path.getLast(), value);
    }

    /**
     * Removes the value at the path. Objects that become empty are removed too, so a skill without a repository has
     * no {@code source}, as after a create.
     */
    static void remove(ObjectNode spec, List<String> path) {
        if (path.size() > 1) {
            var parent = at(spec, path.subList(0, path.size() - 1));
            if (!parent.isObject()) {
                return;
            }
            ((ObjectNode) parent).remove(path.getLast());
            if (parent.isEmpty()) {
                remove(spec, path.subList(0, path.size() - 1));
            }
        } else {
            spec.remove(path.getFirst());
        }
    }

    /** A reference to another entry, the form the registry expects. */
    static ObjectNode reference(String kind, String name) {
        return Requests.JSON.createObjectNode().put("kind", kind).put("name", name);
    }

    private static Field text(String attribute, String... path) {
        return new Field(attribute, Type.TEXT, null, List.of(path));
    }
}
