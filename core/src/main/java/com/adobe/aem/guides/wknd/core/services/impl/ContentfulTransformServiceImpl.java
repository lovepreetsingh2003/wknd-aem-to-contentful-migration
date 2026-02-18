package com.adobe.aem.guides.wknd.core.services.impl;

import com.adobe.aem.guides.wknd.core.services.ContentfulTransformService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.osgi.service.component.annotations.Component;

import java.util.HashMap;
import java.util.Map;

@Component(service = ContentfulTransformService.class, immediate = true)
public class ContentfulTransformServiceImpl
        implements ContentfulTransformService {

    private final Map<String, String> resourceTypeToFieldMap = Map.of(
            "granite/ui/components/coral/foundation/form/textfield", "Symbol",
            "granite/ui/components/coral/foundation/form/textarea", "Text",
            "granite/ui/components/coral/foundation/form/checkbox", "Boolean",
            "granite/ui/components/foundation/form/numberfield","Number",
            "granite/ui/components/coral/foundation/form/pathfield", "Link",
            "granite/ui/components/coral/foundation/form/multifield","Array",
            "cq/gui/components/authoring/dialog/fileupload","Asset",
            "cq/gui/components/coral/common/form/pagefield","Link"
    );

    private final ObjectMapper mapper = new ObjectMapper();

    private final Map<String, ObjectNode> componentToSchemaMap = new HashMap<>();  //Map used in Entry creation

    @Override
    public ArrayNode transform(String componentName, ObjectNode dialogJson) {

        ArrayNode contentTypes = mapper.createArrayNode();
        ObjectNode contentType = mapper.createObjectNode();
        //Change -> put id and publishedVersion in a json object with key sys
        ObjectNode sysNode = mapper.createObjectNode();
        sysNode.putPOJO("id", componentName);
        sysNode.putPOJO("publishedVersion", 1);
        contentType.put("sys", sysNode);
        contentType.put("name", componentName);
        contentType.put("description", "Migrated from AEM component");

        ArrayNode fieldsArray = mapper.createArrayNode();

        // extract form fields
        extractFields(dialogJson, fieldsArray, contentTypes);

        contentType.set("fields", fieldsArray);

        contentTypes.add(contentType);
        componentToSchemaMap.put(componentName, contentType); //Maintaining Hash Map
        return contentTypes;
    }

    private void extractFields(ObjectNode node, ArrayNode fieldsArray, ArrayNode contentTypesArray) {
        node.fields().forEachRemaining(entry -> {
            String key = entry.getKey();  // helpful to provide name to the multi field
            JsonNode value = entry.getValue();

            if(value.has("sling:resourceType") && resourceTypeToFieldMap.containsKey(value.get("sling:resourceType").asText())){

                //Create a contentful field
                JsonNode resourceType = value.get("sling:resourceType");
                ObjectNode contentField = mapToContentfulField(key, value, resourceTypeToFieldMap.get(resourceType.asText()));

                //add the field to array
                fieldsArray.add(contentField);


                if("granite/ui/components/coral/foundation/form/multifield"
                        .equals(value.get("sling:resourceType").asText())){
                    //Creating new content type for fields present in multi field
                    ObjectNode contentType = mapper.createObjectNode();
                    ObjectNode sysNode = mapper.createObjectNode();
                    sysNode.putPOJO("id", key);
                    sysNode.putPOJO("publishedVersion", 1);
                    contentType.put("sys", sysNode);
                    contentType.put("name", key);
                    contentType.put("description", "Migrated from AEM component");
                    ArrayNode childFieldsArray = mapper.createArrayNode();


                    value.get("children").fields().forEachRemaining(childEntry -> {
                        String childKey = childEntry.getKey();
                        JsonNode childValue = childEntry.getValue();
                        if(childValue.has("sling:resourceType") && resourceTypeToFieldMap.containsKey(childValue.get("sling:resourceType").asText())){
                            //Create a contentful field
                            JsonNode childResourceType = childValue.get("sling:resourceType");
                            ObjectNode childContentField = mapToContentfulField(childKey, childValue, resourceTypeToFieldMap.get(childResourceType.asText()));

                            //add the field to array
                            childFieldsArray.add(childContentField);
                        }

                        if (childValue.isObject()) {
                            extractFields((ObjectNode) childValue, childFieldsArray, contentTypesArray);
                        }
                    });

                    contentType.set("fields", childFieldsArray);
                    componentToSchemaMap.put(key,contentType);
                    contentTypesArray.add(contentType);

                    return;
                }
            }

            if (value.isObject()) {
                extractFields((ObjectNode) value, fieldsArray, contentTypesArray);
            }
        });
    }

    private ObjectNode mapToContentfulField(String nodeKey, JsonNode aemField, String contentfulFieldType) {
        ObjectNode field = mapper.createObjectNode();

        switch (contentfulFieldType){
            case "Symbol":
                String name = aemField.get("name").asText().replace("./", "");
                field.put("id", name);
                field.put("name", aemField.get("fieldLabel") != null ? aemField.get("fieldLabel").asText() : name);
                field.put("type","Symbol");
                field.put("required", aemField.get("required") != null ? aemField.get("required").asBoolean() : false);
                break;

            case "Text":
                name = aemField.get("name").asText().replace("./", "");
                field.put("id", name);
                field.put("name", aemField.get("fieldLabel") != null ? aemField.get("fieldLabel").asText() : name);
                field.put("type","Text");
                field.put("required", aemField.get("required") != null ? aemField.get("required").asBoolean() : false);
                break;

            case "Boolean":
                name = aemField.get("name").asText().replace("./", "");
                field.put("id", name);
                field.put("name", aemField.get("fieldLabel") != null ? aemField.get("fieldLabel").asText() : name);
                field.put("type","Boolean");
                field.put("required", aemField.get("required") != null ? aemField.get("required").asBoolean() : false);
                if(aemField.has("checked")){
                    boolean isChecked = aemField.get("checked").asBoolean();
                    ObjectNode defaultValueNode = mapper.createObjectNode();
                    defaultValueNode.put("en-US", isChecked);
                    field.put("defaultValue", defaultValueNode);
                }
                break;

            case "Number":
                name = aemField.get("name").asText().replace("./", "");
                field.put("id", name);
                field.put("name", aemField.get("fieldLabel") != null ? aemField.get("fieldLabel").asText() : name);
                field.put("type","Integer");
                field.put("required", aemField.get("required") != null ? aemField.get("required").asBoolean() : false);
                break;

            case "Link":
                name = aemField.get("name").asText().replace("./", "");
                field.put("id", name);
                field.put("name", aemField.get("fieldLabel") != null ? aemField.get("fieldLabel").asText() : name);
                field.put("type","Link");
                field.put("required", aemField.get("required") != null ? aemField.get("required").asBoolean() : false);
                field.put("linkType", "Entry");
                break;

            case "Array":
                field.put("id", nodeKey);
                field.put("name", aemField.get("fieldLabel") != null ? aemField.get("fieldLabel").asText() : nodeKey);
                field.put("type", "Array");
                if(aemField.has("composite") && aemField.get("composite").asBoolean()){
                    field.put("composite", true);
                }
                field.put("required", aemField.get("required") != null ? aemField.get("required").asBoolean() : false);
                ObjectNode itemsJson = mapper.createObjectNode();
                itemsJson.put("type", "Link");
                ArrayNode validationsArrayNode = mapper.createArrayNode();
                ObjectNode linkContentTypesJson = mapper.createObjectNode();
                ArrayNode contentTypeArray = mapper.createArrayNode();
                contentTypeArray.add(nodeKey);
                linkContentTypesJson.put("linkContentType", contentTypeArray);
                validationsArrayNode.add(linkContentTypesJson);
                itemsJson.put("validations", validationsArrayNode);
                itemsJson.put("linkType", "Entry");
                field.put("items", itemsJson);
                break;

            case "Asset":
                name = aemField.get("name").asText().replace("./", "");
                field.put("id", "fileReference");
                field.put("name", "fileReference");
                field.put("type","Link");
                field.put("required", aemField.get("required") != null ? aemField.get("required").asBoolean() : false);
                field.put("linkType", "Asset");
                break;
        }

        return field;
    }

    @Override
    public Map<String, ObjectNode> getComponentToSchemaMap(){
        return componentToSchemaMap;
    }
}

