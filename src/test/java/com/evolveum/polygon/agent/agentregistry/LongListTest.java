/*
 * Copyright (c) 2026 Evolveum and contributors
 *
 * This work is licensed under European Union Public License v1.2. See LICENSE file for details.
 */

package com.evolveum.polygon.agent.agentregistry;

import com.github.tomakehurst.wiremock.WireMockServer;
import org.identityconnectors.framework.api.ConnectorFacade;
import org.identityconnectors.framework.common.exceptions.ConnectorException;
import org.identityconnectors.framework.common.objects.AttributeBuilder;
import org.identityconnectors.framework.common.objects.ObjectClass;
import org.identityconnectors.framework.common.objects.OperationOptionsBuilder;
import org.identityconnectors.framework.common.objects.filter.Filter;
import org.identityconnectors.framework.common.objects.filter.FilterBuilder;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static com.evolveum.polygon.agent.agentregistry.ConnectorTestSupport.AGENT;
import static com.evolveum.polygon.agent.agentregistry.ConnectorTestSupport.DEPLOYMENT;
import static com.evolveum.polygon.agent.agentregistry.ConnectorTestSupport.MCP_SERVER;
import static com.evolveum.polygon.agent.agentregistry.ConnectorTestSupport.PROMPT;
import static com.evolveum.polygon.agent.agentregistry.ConnectorTestSupport.SKILL;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertThrows;
import static org.testng.Assert.assertTrue;
import static org.testng.Assert.expectThrows;

/**
 * Lists that are longer than the default page of the framework (25 objects) against WireMock. The responses are
 * generated, because the local test environment has only a few entries of each class.
 */
public class LongListTest {

    /** Stops a search that repeats the same page. */
    private static final int HANDLER_LIMIT = 2000;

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
        facade = ConnectorTestSupport.newFacade("http://localhost:" + server.port());
    }

    @DataProvider
    public Object[][] lists() {
        return new Object[][]{
                {AGENT, "/v0/agents"}, {MCP_SERVER, "/v0/mcpservers"}, {PROMPT, "/v0/prompts"},
                {SKILL, "/v0/skills"}, {DEPLOYMENT, "/v0/deployments"}};
    }

    @Test(dataProvider = "lists")
    public void everyEntryIsReturnedOnce(ObjectClass objectClass, String path) {
        // 25 is the default page size of the framework, 500 is the limit sent to the registry.
        for (var count : List.of(0, 24, 25, 26, 60, 500)) {
            server.resetAll();
            stubList(path, count, false);

            var uids = search(objectClass, null);

            assertEquals(uids.size(), count, "Returned objects of " + count);
            assertEquals(new HashSet<>(uids).size(), count, "Different objects of " + count);
            server.verify(1, getRequestedFor(urlPathEqualTo(path)).withQueryParam("limit", equalTo("500")));
        }
    }

    @Test(dataProvider = "lists")
    public void incompleteListIsAnError(ObjectClass objectClass, String path) {
        stubList(path, 500, true);
        var returned = new ArrayList<String>();

        var error = expectThrows(ConnectorException.class, () -> search(objectClass, null, returned));

        assertTrue(error.getMessage().contains("more than 500 entries of the class " + objectClass.getObjectClassValue()),
                error.getMessage());
        assertEquals(returned, List.of());
    }

    /** The filter reads the list inside the search script, so only a timeout can stop a repeated page. */
    @Test(timeOut = 20000)
    public void filteredDeploymentsUseTheSameList() {
        var filter = FilterBuilder.equalTo(AttributeBuilder.build("targetKind", "Agent"));
        stubList("/v0/deployments", 60, false);
        assertEquals(new HashSet<>(search(DEPLOYMENT, filter)).size(), 60);
        server.verify(1, getRequestedFor(urlPathEqualTo("/v0/deployments")));

        server.resetAll();
        stubList("/v0/deployments", 500, true);
        assertThrows(ConnectorException.class, () -> search(DEPLOYMENT, filter));
    }

    private List<String> search(ObjectClass objectClass, Filter filter) {
        return search(objectClass, filter, new ArrayList<>());
    }

    private List<String> search(ObjectClass objectClass, Filter filter, List<String> uids) {
        facade.search(objectClass, filter, object -> {
            uids.add(object.getUid().getUidValue());
            return uids.size() < HANDLER_LIMIT;
        }, new OperationOptionsBuilder().build());
        return uids;
    }

    private static void stubList(String path, int count, boolean more) {
        var items = IntStream.range(0, count)
                .mapToObj(i -> """
                        {"metadata": {"name": "entry-%d", "tag": "latest"}, "spec": {"targetRef": {"kind": "Agent"}}}"""
                        .formatted(i))
                .collect(Collectors.joining(","));
        server.stubFor(get(urlPathEqualTo(path)).willReturn(okJson(
                "{\"items\": [" + items + "]" + (more ? ", \"nextCursor\": \"next\"" : "") + "}")));
    }
}
