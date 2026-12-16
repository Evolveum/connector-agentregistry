/*
 * Copyright (c) 2026 Evolveum and contributors
 *
 * This work is licensed under European Union Public License v1.2. See LICENSE file for details.
 *
 * Deployment search by targetKind. midPoint uses this filter to tell deployed agents from deployed MCP servers.
 * The API has no such filter, so the search reads the full listing (search.all.yaml) and keeps the deployments
 * with the requested kind.
 */

import org.identityconnectors.framework.common.objects.filter.EqualsFilter

objectClass("Deployment") {
    search {
        custom {
            supportedFilter(attribute("targetKind").eq().anySingleValue())
            implementation {
                def requested = filter()
                if (!(requested instanceof EqualsFilter)) {
                    throw new IllegalArgumentException("Deployment search supports only an equality filter on targetKind")
                }
                def kind = requested.attribute.value[0] as String
                for (def object : objectClass("Deployment").search()) {
                    def targetKind = object.getAttributeByName("targetKind")
                    if (targetKind != null && targetKind.value == [kind]) {
                        resultHandler.handle(object)
                    }
                }
            }
        }
    }
}
