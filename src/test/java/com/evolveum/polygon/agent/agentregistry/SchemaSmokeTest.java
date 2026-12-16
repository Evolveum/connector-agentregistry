/*
 * Copyright (c) 2026 Evolveum and contributors
 *
 * This work is licensed under European Union Public License v1.2. See LICENSE file for details.
 */

package com.evolveum.polygon.agent.agentregistry;

import org.identityconnectors.framework.common.objects.AttributeInfo;
import org.identityconnectors.framework.common.objects.ObjectClassInfo;
import org.identityconnectors.framework.common.objects.Schema;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

import java.util.Set;
import java.util.stream.Collectors;

import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertTrue;

/**
 * Checks the schema built from the manifest. The schema needs no connection, so no server is started.
 */
public class SchemaSmokeTest {

    private Schema schema;

    @BeforeClass
    public void loadSchema() {
        schema = ConnectorTestSupport.newFacade("http://localhost:1").schema();
    }

    @Test
    public void agentAttributes() {
        var agent = objectClass("Agent");

        assertTrue(attributeNames(agent).containsAll(Set.of("__UID__", "__NAME__", "tag", "title", "description",
                "instructions", "mcpServers", "skills", "created", "updated")),
                "Agent attributes: " + attributeNames(agent));
        assertTrue(attribute(agent, "mcpServers").isMultiValued(), "mcpServers is multivalued");
        assertTrue(attribute(agent, "skills").isMultiValued(), "skills is multivalued");
    }

    @Test
    public void promptAttributes() {
        var prompt = objectClass("Prompt");

        assertTrue(attributeNames(prompt).containsAll(Set.of("__UID__", "__NAME__", "tag", "description", "content",
                "created", "updated")), "Prompt attributes: " + attributeNames(prompt));
    }

    @Test
    public void skillAttributes() {
        var skill = objectClass("Skill");

        assertTrue(attributeNames(skill).containsAll(Set.of("__UID__", "__NAME__", "tag", "title", "description",
                "repositoryUrl", "repositoryBranch", "repositoryCommit", "repositorySubfolder", "ready", "created",
                "updated")), "Skill attributes: " + attributeNames(skill));
    }

    @Test
    public void mcpServerAttributes() {
        var mcpServer = objectClass("McpServer");

        assertTrue(attributeNames(mcpServer).containsAll(Set.of("__UID__", "__NAME__", "tag", "title", "description",
                "transport", "url", "created", "updated")), "McpServer attributes: " + attributeNames(mcpServer));
    }

    @Test
    public void deploymentAttributes() {
        var deployment = objectClass("Deployment");

        assertTrue(attributeNames(deployment).containsAll(Set.of("__UID__", "__NAME__", "targetKind", "targetName",
                "targetTag", "runtime", "desiredState", "origin", "ready", "created", "updated")),
                "Deployment attributes: " + attributeNames(deployment));
    }

    private ObjectClassInfo objectClass(String name) {
        var found = schema.findObjectClassInfo(name);
        assertNotNull(found, "Object class " + name + " is missing from the schema");
        return found;
    }

    private static Set<String> attributeNames(ObjectClassInfo objectClass) {
        return objectClass.getAttributeInfo().stream().map(AttributeInfo::getName).collect(Collectors.toSet());
    }

    private static AttributeInfo attribute(ObjectClassInfo objectClass, String name) {
        return objectClass.getAttributeInfo().stream()
                .filter(a -> a.getName().equals(name))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Attribute " + name + " is missing"));
    }
}
