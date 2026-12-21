/*
 * Copyright (c) 2026 Evolveum and contributors
 *
 * This work is licensed under European Union Public License v1.2. See LICENSE file for details.
 */

package com.evolveum.polygon.agent.agentregistry;

import org.identityconnectors.framework.api.ConnectorFacade;
import org.identityconnectors.framework.common.exceptions.UnknownUidException;
import org.identityconnectors.framework.common.objects.AttributeBuilder;
import org.identityconnectors.framework.common.objects.AttributeDeltaBuilder;
import org.identityconnectors.framework.common.objects.Name;
import org.identityconnectors.framework.common.objects.ObjectClass;
import org.identityconnectors.framework.common.objects.OperationOptionsBuilder;
import org.identityconnectors.framework.common.objects.Uid;
import org.testng.SkipException;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

import java.util.List;
import java.util.Set;

import static com.evolveum.polygon.agent.agentregistry.ConnectorTestSupport.AGENT;
import static com.evolveum.polygon.agent.agentregistry.ConnectorTestSupport.DEPLOYMENT;
import static com.evolveum.polygon.agent.agentregistry.ConnectorTestSupport.MCP_SERVER;
import static com.evolveum.polygon.agent.agentregistry.ConnectorTestSupport.PROMPT;
import static com.evolveum.polygon.agent.agentregistry.ConnectorTestSupport.SKILL;
import static com.evolveum.polygon.agent.agentregistry.ConnectorTestSupport.get;
import static com.evolveum.polygon.agent.agentregistry.ConnectorTestSupport.searchAll;
import static com.evolveum.polygon.agent.agentregistry.ConnectorTestSupport.uids;
import static com.evolveum.polygon.agent.agentregistry.ConnectorTestSupport.value;
import static com.evolveum.polygon.agent.agentregistry.ConnectorTestSupport.values;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertTrue;

/**
 * Live smoke tests against the agentregistry of the local test environment (agent-management repository). They run
 * in the {@code live-tests} profile and need {@code AGENTREGISTRY_BASE_URL}, for example
 * {@code http://localhost:12121}. The tests skip themselves when it is not set.
 *
 * <p>{@link #catalogEntriesAreCreatedChangedAndDeleted()} writes to the catalog. It uses its own entry name and
 * deletes the entries at the end, also when the test fails. The tests do not depend on any agent in the catalog,
 * because the installation guide adds none.</p>
 */
public class LiveSmokeIT {

    private static final String MCP_URL = "http://agentgateway-proxy.agentgateway-system.svc.cluster.local/mcp/";

    private ConnectorFacade facade;

    @BeforeClass
    public void setUp() {
        var baseUrl = System.getenv("AGENTREGISTRY_BASE_URL");
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new SkipException("AGENTREGISTRY_BASE_URL is not set");
        }
        facade = ConnectorTestSupport.newFacade(baseUrl);
    }

    @Test
    public void connectionIsAccepted() {
        facade.test();
    }

    @Test
    public void sampleCatalogIsFound() {
        var servers = uids(searchAll(facade, MCP_SERVER));

        assertTrue(servers.containsAll(List.of("everything", "website-fetcher")), "MCP servers: " + servers);
        assertNotNull(get(facade, MCP_SERVER, "everything"));
    }

    @Test
    public void runningAgentsAreDiscovered() {
        var targets = searchAll(facade, DEPLOYMENT).stream()
                .filter(d -> "Agent".equals(value(d, "targetKind")))
                .map(d -> (String) value(d, "targetName"))
                .toList();

        assertTrue(targets.containsAll(List.of("support-agent", "research-agent")), "Deployed agents: " + targets);
    }

    @Test
    public void catalogEntriesAreCreatedChangedAndDeleted() {
        var name = "connector-live-test";
        var options = new OperationOptionsBuilder().build();
        try {
            facade.create(PROMPT, Set.of(new Name(name),
                    AttributeBuilder.build("content", "You test the connector.")), options);
            // No repository, so the registry does not contact any Git server.
            facade.create(SKILL, Set.of(new Name(name), AttributeBuilder.build("title", "Live test")), options);
            facade.create(MCP_SERVER, Set.of(new Name(name),
                    AttributeBuilder.build("transport", "streamable-http"),
                    AttributeBuilder.build("url", MCP_URL + "demo-tools")), options);
            facade.create(AGENT, Set.of(new Name(name),
                    AttributeBuilder.build("title", "Live test"),
                    AttributeBuilder.build("instructions", name),
                    AttributeBuilder.build("mcpServers", "website-fetcher"),
                    AttributeBuilder.build("skills", name)), options);

            var agent = get(facade, AGENT, name);
            assertNotNull(agent, "Created agent is not readable");
            assertEquals(value(agent, "instructions"), name);
            assertEquals(values(agent, "mcpServers"), List.of("website-fetcher"));
            assertEquals(values(agent, "skills"), List.of(name));
            assertEquals(value(get(facade, PROMPT, name), "content"), "You test the connector.");
            assertEquals(value(get(facade, SKILL, name), "title"), "Live test");
            assertEquals(value(get(facade, MCP_SERVER, name), "transport"), "streamable-http");
            assertTrue(uids(searchAll(facade, PROMPT)).contains(name), "Prompt is not listed");
            assertTrue(uids(searchAll(facade, SKILL)).contains(name), "Skill is not listed");

            facade.updateDelta(AGENT, new Uid(name), Set.of(
                    AttributeDeltaBuilder.build("description", "Changed by the live test"),
                    AttributeDeltaBuilder.build("mcpServers", List.of(name), null)), options);
            facade.updateDelta(PROMPT, new Uid(name),
                    Set.of(AttributeDeltaBuilder.build("content", "You test the update.")), options);
            facade.updateDelta(MCP_SERVER, new Uid(name),
                    Set.of(AttributeDeltaBuilder.build("url", MCP_URL + "everything")), options);

            agent = get(facade, AGENT, name);
            assertEquals(value(agent, "description"), "Changed by the live test");
            assertEquals(value(agent, "title"), "Live test", "Unchanged title was lost");
            assertEquals(value(agent, "instructions"), name, "Unchanged instructions were lost");
            assertEquals(values(agent, "mcpServers"), List.of("website-fetcher", name));
            assertEquals(value(agent, "tag"), "latest");
            assertEquals(value(get(facade, PROMPT, name), "content"), "You test the update.");
            assertEquals(value(get(facade, MCP_SERVER, name), "url"), MCP_URL + "everything");

            for (var objectClass : List.of(AGENT, MCP_SERVER, SKILL, PROMPT)) {
                facade.delete(objectClass, new Uid(name), options);
                assertNull(get(facade, objectClass, name), objectClass + " is still in the catalog");
            }
        } finally {
            for (var objectClass : List.of(AGENT, MCP_SERVER, SKILL, PROMPT)) {
                deleteQuietly(objectClass, name);
            }
        }
    }

    private void deleteQuietly(ObjectClass objectClass, String name) {
        try {
            facade.delete(objectClass, new Uid(name), new OperationOptionsBuilder().build());
        } catch (UnknownUidException expected) {
            // Already deleted by the test.
        }
    }
}
