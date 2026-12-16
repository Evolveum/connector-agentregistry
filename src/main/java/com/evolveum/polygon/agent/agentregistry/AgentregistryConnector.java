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
 * Groovy files under {@code objects/}. Only the create of catalog agents, prompts and skills is written in Java, see
 * {@link CatalogCreate}.
 */
@ConnectorClass(
        displayNameKey = "manifest.connector.display",
        configurationClass = AgentregistryConfiguration.class,
        messageCatalogPaths = "Messages")
public class AgentregistryConnector extends ManifestBasedConnector {

    @Override
    public ObjectClassHandler handlerFor(ObjectClass objectClass) {
        var handler = super.handlerFor(objectClass);
        var kind = CatalogCreate.KINDS.get(objectClass.getObjectClassValue());
        return kind == null ? handler : new CreatingHandler(handler, new CatalogCreate(context(), kind));
    }
}
