/*
 * Copyright (c) 2026 Evolveum and contributors
 *
 * This work is licensed under European Union Public License v1.2. See LICENSE file for details.
 */

package com.evolveum.polygon.agent.agentregistry;

import com.github.tomakehurst.wiremock.WireMockServer;
import org.identityconnectors.framework.api.ConnectorFacade;
import org.identityconnectors.framework.common.objects.AttributeBuilder;
import org.identityconnectors.framework.common.objects.ConnectorObject;
import org.identityconnectors.framework.common.objects.Name;
import org.identityconnectors.framework.common.objects.ObjectClass;
import org.identityconnectors.framework.common.objects.OperationOptionsBuilder;
import org.identityconnectors.framework.common.objects.filter.FilterBuilder;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;

import java.util.ArrayList;
import java.util.List;

import static com.evolveum.polygon.agent.agentregistry.ConnectorTestSupport.AGENT;
import static com.evolveum.polygon.agent.agentregistry.ConnectorTestSupport.DEPLOYMENT;
import static com.evolveum.polygon.agent.agentregistry.ConnectorTestSupport.MCP_SERVER;
import static com.evolveum.polygon.agent.agentregistry.ConnectorTestSupport.PROMPT;
import static com.evolveum.polygon.agent.agentregistry.ConnectorTestSupport.SKILL;
import static com.evolveum.polygon.agent.agentregistry.ConnectorTestSupport.byUid;
import static com.evolveum.polygon.agent.agentregistry.ConnectorTestSupport.fixture;
import static com.evolveum.polygon.agent.agentregistry.ConnectorTestSupport.get;
import static com.evolveum.polygon.agent.agentregistry.ConnectorTestSupport.searchAll;
import static com.evolveum.polygon.agent.agentregistry.ConnectorTestSupport.uids;
import static com.evolveum.polygon.agent.agentregistry.ConnectorTestSupport.value;
import static com.evolveum.polygon.agent.agentregistry.ConnectorTestSupport.values;
import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.absent;
import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNull;

/**
 * Smoke tests against WireMock that serves agentregistry API responses recorded from the local test environment
 * (agent-management repository): one approved agent, two approved MCP servers, one prompt and five discovered
 * deployments. The skill and the agent that uses it were recorded with a temporary entry, connector-write-check.
 */
public class MockSmokeTest {

    private static final String SUPPORT_DEPLOYMENT = "discovered-support-agent-2f73781717b0";
    private static final String CHECK = "connector-write-check";

    private static WireMockServer server;

    private ConnectorFacade facade;

    @BeforeClass
    public static void startServer() {
        server = new WireMockServer(wireMockConfig().dynamicPort());
        server.start();
    }

    @AfterClass
    public static void stopServer() {
        server.stop();
    }

    @BeforeMethod
    public void setUp() {
        server.resetAll();
        server.stubFor(get(urlPathEqualTo("/v0/agents"))
                .withQueryParam("latestOnly", equalTo("true"))
                .withQueryParam("limit", equalTo("500"))
                .willReturn(okJson(fixture("agents.json"))));
        server.stubFor(get(urlPathEqualTo("/v0/agents/support-agent")).willReturn(okJson(fixture("agent_support-agent.json"))));
        server.stubFor(get(urlPathEqualTo("/v0/mcpservers"))
                .withQueryParam("latestOnly", equalTo("true"))
                .withQueryParam("limit", equalTo("500"))
                .willReturn(okJson(fixture("mcpservers.json"))));
        server.stubFor(get(urlPathEqualTo("/v0/mcpservers/everything")).willReturn(okJson(fixture("mcpserver_everything.json"))));
        server.stubFor(get(urlPathEqualTo("/v0/deployments"))
                .withQueryParam("limit", equalTo("500"))
                .willReturn(okJson(fixture("deployments.json"))));
        server.stubFor(get(urlPathEqualTo("/v0/deployments/" + SUPPORT_DEPLOYMENT))
                .willReturn(okJson(fixture("deployment_support-agent.json"))));
        server.stubFor(get(urlPathEqualTo("/v0/agents/" + CHECK)).willReturn(okJson(fixture("agent_connector-write-check.json"))));
        server.stubFor(get(urlPathEqualTo("/v0/prompts"))
                .withQueryParam("latestOnly", equalTo("true"))
                .withQueryParam("limit", equalTo("500"))
                .willReturn(okJson(fixture("prompts.json"))));
        server.stubFor(get(urlPathEqualTo("/v0/prompts/support-prompt")).willReturn(okJson(fixture("prompt_support-prompt.json"))));
        server.stubFor(get(urlPathEqualTo("/v0/skills"))
                .withQueryParam("latestOnly", equalTo("true"))
                .withQueryParam("limit", equalTo("500"))
                .willReturn(okJson(fixture("skills.json"))));
        server.stubFor(get(urlPathEqualTo("/v0/skills/" + CHECK)).willReturn(okJson(fixture("skill_connector-write-check.json"))));
        server.stubFor(get(urlPathEqualTo("/v0/prompts/unknown")).willReturn(aResponse().withStatus(404)
                .withHeader("Content-Type", "application/problem+json").withBody(fixture("prompt_not_found.json"))));
        server.stubFor(get(urlPathEqualTo("/v0/skills/unknown")).willReturn(aResponse().withStatus(404)
                .withHeader("Content-Type", "application/problem+json").withBody(fixture("skill_not_found.json"))));
        for (var path : List.of("/v0/agents/unknown", "/v0/mcpservers/unknown", "/v0/deployments/unknown")) {
            server.stubFor(get(urlPathEqualTo(path)).willReturn(aResponse().withStatus(404)
                    .withHeader("Content-Type", "application/problem+json")
                    .withBody(fixture("not_found.json"))));
        }
        server.stubFor(get(urlPathEqualTo("/v0/health")).willReturn(okJson("{\"status\":\"ok\"}")));
        facade = ConnectorTestSupport.newFacade("http://localhost:" + server.port());
    }

    @Test
    public void testConnectionCallsTheHealthEndpoint() {
        facade.test();

        server.verify(getRequestedFor(urlPathEqualTo("/v0/health")));
    }

    @Test
    public void agentsAreReadWithTheirMcpServers() {
        var agents = searchAll(facade, AGENT);

        assertEquals(uids(agents), List.of("support-agent"));
        var support = byUid(agents, "support-agent");
        assertEquals(support.getName().getNameValue(), "support-agent");
        assertEquals(value(support, "tag"), "latest");
        assertEquals(value(support, "title"), "Support agent");
        assertEquals(value(support, "instructions"), "support-prompt");
        assertEquals(values(support, "mcpServers"), List.of("everything", "website-fetcher"));
        assertEquals(values(support, "skills"), List.of());
        assertNotNull(value(support, "created"));
    }

    @Test
    public void agentIsReadWithItsPromptAndSkills() {
        var agent = get(facade, AGENT, CHECK);

        assertNotNull(agent);
        assertEquals(value(agent, "instructions"), CHECK);
        assertEquals(values(agent, "skills"), List.of(CHECK));
        assertEquals(values(agent, "mcpServers"), List.of());
    }

    @Test
    public void promptsAreRead() {
        var prompts = searchAll(facade, PROMPT);

        assertEquals(uids(prompts), List.of("support-prompt"));
        var prompt = byUid(prompts, "support-prompt");
        assertEquals(value(prompt, "tag"), "latest");
        assertEquals(value(prompt, "description"), "System prompt of the support agent");
        assertEquals(value(prompt, "content"), "You help the support team.");
        assertNotNull(value(prompt, "created"));
    }

    @Test
    public void promptIsReadByUid() {
        var prompt = get(facade, PROMPT, "support-prompt");

        assertNotNull(prompt);
        assertEquals(value(prompt, "content"), "You help the support team.");
    }

    @Test
    public void skillsAreReadWithTheirSource() {
        var skills = searchAll(facade, SKILL);

        assertEquals(uids(skills), List.of(CHECK));
        var skill = byUid(skills, CHECK);
        assertEquals(value(skill, "title"), "Connector check");
        assertEquals(value(skill, "repositoryUrl"), "https://github.com/example/skills.git");
        assertEquals(value(skill, "repositoryBranch"), "main");
        assertEquals(value(skill, "repositorySubfolder"), "check");
        assertNull(value(skill, "repositoryCommit"));
        // The registry could not read the example repository.
        assertEquals(value(skill, "ready"), "False");
    }

    @Test
    public void skillIsReadByUid() {
        var skill = get(facade, SKILL, CHECK);

        assertNotNull(skill);
        assertEquals(value(skill, "repositoryUrl"), "https://github.com/example/skills.git");
    }

    @Test
    public void agentIsReadByUid() {
        var support = get(facade, AGENT, "support-agent");

        assertNotNull(support);
        assertEquals(values(support, "mcpServers"), List.of("everything", "website-fetcher"));
        server.verify(getRequestedFor(urlPathEqualTo("/v0/agents/support-agent")));
    }

    @Test
    public void mcpServersAreRead() {
        var servers = searchAll(facade, MCP_SERVER);

        assertEquals(uids(servers), List.of("everything", "website-fetcher"));
        var everything = byUid(servers, "everything");
        assertEquals(value(everything, "title"), "Everything");
        assertEquals(value(everything, "transport"), "streamable-http");
        assertEquals(value(everything, "url"),
                "http://agentgateway-proxy.agentgateway-system.svc.cluster.local/mcp/everything");
    }

    @Test
    public void mcpServerIsReadByUid() {
        var everything = get(facade, MCP_SERVER, "everything");

        assertNotNull(everything);
        assertEquals(value(everything, "transport"), "streamable-http");
    }

    @Test
    public void deploymentsShowWhatRunsInKagent() {
        var deployments = searchAll(facade, DEPLOYMENT);

        assertEquals(deployments.size(), 5);
        var support = byUid(deployments, SUPPORT_DEPLOYMENT);
        assertEquals(value(support, "targetKind"), "Agent");
        assertEquals(value(support, "targetName"), "support-agent");
        assertEquals(value(support, "targetTag"), "unknown");
        assertEquals(value(support, "runtime"), "kagent");
        assertEquals(value(support, "desiredState"), "deployed");
        assertEquals(value(support, "origin"), "discovered");
        assertEquals(value(support, "ready"), "True");
    }

    @Test
    public void deploymentsAreFilteredByTargetKind() {
        var results = new ArrayList<ConnectorObject>();
        facade.search(DEPLOYMENT, FilterBuilder.equalTo(AttributeBuilder.build("targetKind", "Agent")), results::add,
                new OperationOptionsBuilder().build());

        assertEquals(results.stream().map(d -> (String) value(d, "targetName")).sorted().toList(),
                List.of("agent-created-using-gui", "research-agent", "support-agent"));
    }

    @Test
    public void deploymentIsReadByUid() {
        var support = get(facade, DEPLOYMENT, SUPPORT_DEPLOYMENT);

        assertNotNull(support);
        assertEquals(value(support, "targetName"), "support-agent");
    }

    /** midPoint searches by __NAME__ to find the conflicting object after a create ends with "already exists". */
    @Test
    public void everyClassIsFoundByName() {
        assertEquals(findByName(AGENT, "support-agent"), List.of("support-agent"));
        assertEquals(findByName(MCP_SERVER, "everything"), List.of("everything"));
        assertEquals(findByName(PROMPT, "support-prompt"), List.of("support-prompt"));
        assertEquals(findByName(SKILL, CHECK), List.of(CHECK));
        assertEquals(findByName(DEPLOYMENT, SUPPORT_DEPLOYMENT), List.of(SUPPORT_DEPLOYMENT));
        assertEquals(findByName(AGENT, "unknown"), List.of());
    }

    @Test
    public void unknownObjectsReturnNothing() {
        assertNull(get(facade, AGENT, "unknown"));
        assertNull(get(facade, MCP_SERVER, "unknown"));
        assertNull(get(facade, DEPLOYMENT, "unknown"));
        assertNull(get(facade, PROMPT, "unknown"));
        assertNull(get(facade, SKILL, "unknown"));
    }

    @Test
    public void noCredentialsAreSent() {
        searchAll(facade, AGENT);
        searchAll(facade, DEPLOYMENT);

        server.verify(anyRequestedFor(anyUrl()).withHeader("Authorization", absent()));
    }

    private List<String> findByName(ObjectClass objectClass, String name) {
        var results = new ArrayList<ConnectorObject>();
        facade.search(objectClass, FilterBuilder.equalTo(new Name(name)), results::add, new OperationOptionsBuilder().build());
        return uids(results);
    }
}
