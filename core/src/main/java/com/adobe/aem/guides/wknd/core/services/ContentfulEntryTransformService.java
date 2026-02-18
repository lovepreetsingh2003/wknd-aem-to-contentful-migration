package com.adobe.aem.guides.wknd.core.services;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.apache.sling.api.resource.ResourceResolver;

public interface ContentfulEntryTransformService {
    void toContentfulEntry(
            ResourceResolver resolver,
            ObjectNode componentUsage,
            ArrayNode contentfulEntryJsonArray,
            String locale
    );
}
