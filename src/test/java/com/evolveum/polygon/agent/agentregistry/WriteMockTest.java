/*
 * Copyright (c) 2026 Evolveum and contributors
 *
 * This work is licensed under European Union Public License v1.2. See LICENSE file for details.
 */

package com.evolveum.polygon.agent.agentregistry;

import com.github.tomakehurst.wiremock.WireMockServer;
import org.identityconnectors.framework.api.ConnectorFacade;
import org.identityconnectors.framework.common.exceptions.AlreadyExistsException;
import org.identityconnectors.framework.common.exceptions.InvalidAttributeValueException;
import org.identityconnectors.framework.common.exceptions.UnknownUidException;
import org.identityconnectors.framework.common.objects.Attribute;
import org.identityconnectors.framework.common.objects.AttributeBuilder;
import org.identityconnectors.framework.common.objects.Name;
import org.identityconnectors.framework.common.objects.OperationOptions;
import org.identityconnectors.framework.common.objects.OperationOptionsBuilder;
import org.identityconnectors.framework.common.objects.Uid;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;

import java.util.Set;

import static com.evolveum.polygon.agent.agentregistry.ConnectorTestSupport.AGENT;
import static com.evolveum.polygon.agent.agentregistry.ConnectorTestSupport.MCP_SERVER;
import static com.evolveum.polygon.agent.agentregistry.ConnectorTestSupport.PROMPT;
import static com.evolveum.polygon.agent.agentregistry.ConnectorTestSupport.SKILL;
import static com.evolveum.polygon.agent.agentregistry.ConnectorTestSupport.fixture;
import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.delete;
import static com.github.tomakehurst.wiremock.client.WireMock.deleteRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertThrows;
import static org.testng.Assert.assertTrue;
import static org.testng.Assert.expectThrows;

/**
 * Create and delete of catalog agents, prompts and skills against WireMock. The apply and delete responses were
 * recorded from the local agentregistry 0.5.0.
 */
public class WriteMockTest {

    private static final String APPLY = "/v0/apply";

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
        server.stubFor(get(urlPathEqualTo("/v0/agents/docs-agent"))
                .willReturn(aResponse().withStatus(404).withBody(fixture("not_found.json"))));
        server.stubFor(get(urlPathEqualTo("/v0/prompts/docs-prompt"))
                .willReturn(aResponse().withStatus(404).withBody(fixture("prompt_not_found.json"))));
        server.stubFor(get(urlPathEqualTo("/v0/skills/docs-skill"))
                .willReturn(aResponse().withStatus(404).withBody(fixture("skill_not_found.json"))));
        facade = ConnectorTestSupport.newFacade(server.baseUrl());
    }

    @Test
    public void agentIsCreatedThroughApply() {
        server.stubFor(post(urlPathEqualTo(APPLY)).willReturn(okJson(fixture("apply_created.json"))));

        var uid = facade.create(AGENT, Set.of(
                new Name("docs-agent"),
                attribute("title", "Docs agent"),
                attribute("description", "Reads documentation"),
                attribute("instructions", "support-prompt"),
                AttributeBuilder.build("mcpServers", "website-fetcher", "everything"),
                attribute("skills", "docs-skill")), options());

        assertEquals(uid.getUidValue(), "docs-agent");
        server.verify(postRequestedFor(urlPathEqualTo(APPLY))
                .withHeader("Content-Type", equalTo("application/json"))
                .withRequestBody(equalToJson("""
                        {"apiVersion": "ar.dev/v1alpha1", "kind": "Agent",
                         "metadata": {"name": "docs-agent"},
                         "spec": {"title": "Docs agent", "description": "Reads documentation",
                                  "instructions": {"kind": "Prompt", "name": "support-prompt"},
                                  "mcpServers": [{"kind": "MCPServer", "name": "website-fetcher"},
                                                 {"kind": "MCPServer", "name": "everything"}],
                                  "skills": [{"kind": "Skill", "name": "docs-skill"}]}}""")));
    }

    @Test
    public void promptIsCreatedThroughApply() {
        server.stubFor(post(urlPathEqualTo(APPLY)).willReturn(okJson(fixture("apply_prompt_created.json"))));

        var uid = facade.create(PROMPT, Set.of(
                new Name("docs-prompt"),
                attribute("description", "Prompt of the docs agent"),
                attribute("content", "You answer from the documentation.")), options());

        assertEquals(uid.getUidValue(), "docs-prompt");
        server.verify(postRequestedFor(urlPathEqualTo(APPLY)).withRequestBody(equalToJson("""
                {"apiVersion": "ar.dev/v1alpha1", "kind": "Prompt", "metadata": {"name": "docs-prompt"},
                 "spec": {"description": "Prompt of the docs agent",
                          "content": "You answer from the documentation."}}""")));
    }

    @Test
    public void skillIsCreatedWithItsSource() {
        server.stubFor(post(urlPathEqualTo(APPLY)).willReturn(okJson(fixture("apply_skill_created.json"))));

        var uid = facade.create(SKILL, Set.of(
                new Name("docs-skill"),
                attribute("title", "Docs skill"),
                attribute("repositoryUrl", "https://git.example.com/skills.git"),
                attribute("repositoryBranch", "main"),
                attribute("repositorySubfolder", "docs")), options());

        assertEquals(uid.getUidValue(), "docs-skill");
        server.verify(postRequestedFor(urlPathEqualTo(APPLY)).withRequestBody(equalToJson("""
                {"apiVersion": "ar.dev/v1alpha1", "kind": "Skill", "metadata": {"name": "docs-skill"},
                 "spec": {"title": "Docs skill",
                          "source": {"repository": {"url": "https://git.example.com/skills.git",
                                                    "branch": "main", "subfolder": "docs"}}}}""")));
    }

    @Test
    public void skillWithoutRepositoryHasNoSource() {
        server.stubFor(post(urlPathEqualTo(APPLY)).willReturn(okJson(fixture("apply_skill_created.json"))));

        facade.create(SKILL, Set.of(new Name("docs-skill"), attribute("title", "Docs skill")), options());

        server.verify(postRequestedFor(urlPathEqualTo(APPLY)).withRequestBody(equalToJson("""
                {"apiVersion": "ar.dev/v1alpha1", "kind": "Skill", "metadata": {"name": "docs-skill"},
                 "spec": {"title": "Docs skill"}}""")));
    }

    @Test
    public void existingPromptIsNotOverwritten() {
        server.stubFor(get(urlPathEqualTo("/v0/prompts/support-prompt"))
                .willReturn(okJson(fixture("prompt_support-prompt.json"))));

        assertThrows(AlreadyExistsException.class,
                () -> facade.create(PROMPT, Set.of(new Name("support-prompt")), options()));
        server.verify(0, postRequestedFor(urlPathEqualTo(APPLY)));
    }

    @Test
    public void attributesOfAnotherKindAreRejected() {
        // title belongs to agents and skills, not to prompts.
        assertThrows(InvalidAttributeValueException.class,
                () -> facade.create(PROMPT, Set.of(new Name("docs-prompt"), attribute("title", "Docs")), options()));
        server.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    public void onlyTheNameIsRequired() {
        server.stubFor(post(urlPathEqualTo(APPLY)).willReturn(okJson(fixture("apply_created.json"))));

        facade.create(AGENT, Set.of(new Name("docs-agent")), options());

        server.verify(postRequestedFor(urlPathEqualTo(APPLY)).withRequestBody(equalToJson("""
                {"apiVersion": "ar.dev/v1alpha1", "kind": "Agent", "metadata": {"name": "docs-agent"}, "spec": {}}""")));
    }

    @Test
    public void existingAgentIsNotOverwritten() {
        server.stubFor(get(urlPathEqualTo("/v0/agents/support-agent"))
                .willReturn(okJson(fixture("agent_support-agent.json"))));

        assertThrows(AlreadyExistsException.class,
                () -> facade.create(AGENT, Set.of(new Name("support-agent")), options()));
        server.verify(0, postRequestedFor(urlPathEqualTo(APPLY)));
    }

    @Test
    public void rejectedApplyIsReported() {
        // The registry answers with HTTP 200 also when it rejects the entry.
        server.stubFor(post(urlPathEqualTo(APPLY)).willReturn(okJson(fixture("apply_failed.json"))));

        var error = expectThrows(InvalidAttributeValueException.class, () -> facade.create(AGENT,
                Set.of(new Name("docs-agent"), attribute("mcpServers", "does-not-exist")), options()));
        assertTrue(error.getMessage().contains("referenced resource not found"), error.getMessage());
    }

    @Test
    public void invalidNameIsRejectedWithoutARequest() {
        assertThrows(InvalidAttributeValueException.class,
                () -> facade.create(AGENT, Set.of(new Name("../mcpservers/everything")), options()));
        server.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    public void readOnlyAttributesAreRejected() {
        assertThrows(InvalidAttributeValueException.class,
                () -> facade.create(AGENT, Set.of(new Name("docs-agent"), attribute("tag", "v1")), options()));
        server.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    public void agentIsDeletedWithTheLatestTag() {
        server.stubFor(delete(urlPathEqualTo("/v0/agents/support-agent/latest")).willReturn(aResponse().withStatus(204)));

        facade.delete(AGENT, new Uid("support-agent"), options());

        server.verify(deleteRequestedFor(urlPathEqualTo("/v0/agents/support-agent/latest")));
    }

    @Test
    public void deletingAnUnknownAgentFails() {
        server.stubFor(delete(urlPathEqualTo("/v0/agents/docs-agent/latest"))
                .willReturn(aResponse().withStatus(404).withBody(fixture("delete_not_found.json"))));

        assertThrows(UnknownUidException.class, () -> facade.delete(AGENT, new Uid("docs-agent"), options()));
    }

    @Test
    public void promptAndSkillAreDeletedWithTheLatestTag() {
        server.stubFor(delete(urlPathEqualTo("/v0/prompts/support-prompt/latest")).willReturn(aResponse().withStatus(204)));
        server.stubFor(delete(urlPathEqualTo("/v0/skills/docs-skill/latest")).willReturn(aResponse().withStatus(204)));

        facade.delete(PROMPT, new Uid("support-prompt"), options());
        facade.delete(SKILL, new Uid("docs-skill"), options());

        server.verify(deleteRequestedFor(urlPathEqualTo("/v0/prompts/support-prompt/latest")));
        server.verify(deleteRequestedFor(urlPathEqualTo("/v0/skills/docs-skill/latest")));
    }

    @Test
    public void deletingAnUnknownPromptFails() {
        server.stubFor(delete(urlPathEqualTo("/v0/prompts/docs-prompt/latest"))
                .willReturn(aResponse().withStatus(404).withBody(fixture("delete_prompt_not_found.json"))));

        assertThrows(UnknownUidException.class, () -> facade.delete(PROMPT, new Uid("docs-prompt"), options()));
    }

    @Test
    public void mcpServersStayReadOnly() {
        assertThrows(UnsupportedOperationException.class,
                () -> facade.create(MCP_SERVER, Set.of(new Name("demo-tools")), options()));
        assertThrows(UnsupportedOperationException.class,
                () -> facade.delete(MCP_SERVER, new Uid("everything"), options()));
        server.verify(0, anyRequestedFor(anyUrl()));
    }

    private static Attribute attribute(String name, Object value) {
        return AttributeBuilder.build(name, value);
    }

    private static OperationOptions options() {
        return new OperationOptionsBuilder().build();
    }
}
