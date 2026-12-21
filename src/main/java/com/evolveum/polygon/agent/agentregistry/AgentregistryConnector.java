/*
 * Copyright (c) 2026 Evolveum and contributors
 *
 * This work is licensed under European Union Public License v1.2. See LICENSE file for details.
 */

package com.evolveum.polygon.agent.agentregistry;

import com.evolveum.polygon.conndev.spi.ObjectClassHandler;
import com.evolveum.polygon.scimrest.groovy.impl.ManifestBasedConnector;
import org.identityconnectors.framework.common.objects.ObjectClass;
import org.identityconnectors.framework.spi.ConnectorClass;

/**
 * Low-code connector described by {@code connector.manifest.yaml}. Schema, search and delete live in the YAML and
 * Groovy files under {@code objects/}. Only create and update of catalog agents, prompts, skills and MCP servers are
 * written in Java, see {@link CatalogCreate} and {@link CatalogUpdate}.
 */
@ConnectorClass(
        displayNameKey = "manifest.connector.display",
        configurationClass = AgentregistryConfiguration.class,
        messageCatalogPaths = "Messages")
public class AgentregistryConnector extends ManifestBasedConnector {

    @Override
    public ObjectClassHandler handlerFor(ObjectClass objectClass) {
        var handler = super.handlerFor(objectClass);
        var kind = CatalogKind.KINDS.get(objectClass.getObjectClassValue());
        return kind == null ? handler
                : new WritableHandler(handler, new CatalogCreate(context(), kind), new CatalogUpdate(context(), kind));
    }
}
