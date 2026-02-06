package com.adobe.aem.guides.wknd.core.services;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

public interface ContentfulTransformService {
    ArrayNode transform(String componentName, ObjectNode aemDialogJson);
}
