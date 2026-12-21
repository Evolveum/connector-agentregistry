/*
 * Copyright (c) 2026 Evolveum and contributors
 *
 * This work is licensed under European Union Public License v1.2. See LICENSE file for details.
 */

package com.evolveum.polygon.agent.agentregistry;

import com.evolveum.polygon.scimrest.groovy.impl.ReadOnlyConfiguration;

/**
 * Configuration of the agentregistry connector. Only the base address, the bearer token and the TLS settings are used.
 * The agentregistry API of the local test environment has no authentication, so the token stays empty there. The base
 * class has this name in the SCIMREST framework. It does not make the connector read-only.
 */
public class AgentregistryConfiguration extends ReadOnlyConfiguration {

    static final String TEST_ENDPOINT = "/v0/health";

    public AgentregistryConfiguration() {
        // ConnId reads configurationOverride.properties only to hide the properties marked "ignore". Other values in
        // that file are not applied, so the test endpoint is set here. It is hidden in midPoint by the override file.
        setRestTestEndpoint(TEST_ENDPOINT);
        // The framework trusts every certificate by default. A registry behind HTTPS has its certificate checked
        // unless the resource turns the check off.
        setTrustAllCertificates(false);
    }
}
