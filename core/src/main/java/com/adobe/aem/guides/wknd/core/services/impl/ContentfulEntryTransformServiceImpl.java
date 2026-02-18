package com.adobe.aem.guides.wknd.core.services.impl;

import com.adobe.aem.guides.wknd.core.services.ContentfulEntryTransformService;
import com.adobe.aem.guides.wknd.core.services.ContentfulTransformService;
//import com.contentful.java.cma.model.*;
import com.contentful.java.cma.CMAClient;
import com.contentful.java.cma.model.*;
import com.day.cq.dam.api.Asset;
import com.day.cq.dam.api.Rendition;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.POJONode;
//import com.contentful.java.cma.CMAClient;
import org.apache.http.HttpResponse;
import org.apache.http.client.methods.HttpPost;
import org.apache.http.entity.ContentType;
import org.apache.http.entity.InputStreamEntity;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.impl.client.HttpClients;
import org.apache.http.util.EntityUtils;
import org.apache.sling.api.resource.*;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Array;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Component(service = ContentfulEntryTransformService.class, immediate = true)
public class ContentfulEntryTransformServiceImpl implements ContentfulEntryTransformService {

    @Reference
    private ContentfulTransformService contentfulTransformService;

//    @Reference
//    private ResourceResolverFactory resolverFactory;

    private final ObjectMapper mapper = new ObjectMapper();

    private Map<String, ObjectNode> componentSchemaMap = new HashMap<>();

    private static final String CHARACTERS =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
    private static final SecureRandom RANDOM = new SecureRandom();

    public static String generateId(int length) {
        StringBuilder sb = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            sb.append(CHARACTERS.charAt(RANDOM.nextInt(CHARACTERS.length())));
        }
        return sb.toString();
    }

//    private ResourceResolver getServiceResolver() throws LoginException {
//
//        Map<String, Object> params = new HashMap<>();
//        params.put(ResourceResolverFactory.SUBSERVICE, "migrationService");
//
//        return resolverFactory.getServiceResourceResolver(params);
//    }

    public ObjectNode createEntrySkeleton(String contentTypeId) {
        //Create Skeleton for an entry JSON
        ObjectNode entry = mapper.createObjectNode();

        ObjectNode sys = mapper.createObjectNode();
        ObjectNode ctLink = mapper.createObjectNode();
        ObjectNode ctSys = mapper.createObjectNode();
        ObjectNode fieldsObj = mapper.createObjectNode();

        ctSys.put("id", contentTypeId);
        ctSys.put("type", "Link");
        ctSys.put("linkType", "ContentType");

        ctLink.set("sys", ctSys);
        sys.putPOJO("id", generateId(22));
        sys.putPOJO("publishedVersion", 1);
        sys.set("contentType", ctLink);

        entry.set("sys", sys);
        entry.set("fields", fieldsObj);

        return entry;
    }

    public void handleSymbolField(String fieldId, String fieldValue, String locale, ObjectNode fieldsObj){
        ObjectNode localeNode = mapper.createObjectNode();
        localeNode.putPOJO(locale, fieldValue);
        fieldsObj.putPOJO(fieldId, localeNode);
    }

    public void handleBooleanField(String fieldId, Boolean fieldValue, String locale, ObjectNode fieldsObj){
        ObjectNode localeNode = mapper.createObjectNode();
        localeNode.putPOJO(locale, fieldValue);
        fieldsObj.putPOJO(fieldId, localeNode);
    }

    public void handleDefaultBooleanValue(String fieldId, String locale, JsonNode fieldDef, ObjectNode fieldsObj){
        ObjectNode localNode = mapper.createObjectNode();
        if (fieldDef.has("defaultValue")) {
            boolean defaultBooleanValue = fieldDef.get("defaultValue").get(locale).asBoolean();
            localNode.putPOJO(locale, defaultBooleanValue);
            fieldsObj.putPOJO(fieldId, localNode);
        } else {
            localNode.putPOJO(locale, false);
            fieldsObj.putPOJO(fieldId, localNode);
        }
    }

    public void handleCompositeTrueMultiReference(ResourceResolver resolver, String locale, ObjectNode componentUsage, ObjectNode fieldsObj, JsonNode fieldDef, ArrayNode contentfulEntryJsonArray) throws LoginException {
        String componentNodePath = componentUsage.get("componentNodePath").asText();
        String fieldId = fieldDef.get("id").asText();

            ObjectNode allowedContentTypeSchema = componentSchemaMap.get(fieldId);
            ArrayNode allowedContentTypeFieldsSchema = (ArrayNode) allowedContentTypeSchema.get("fields");
            Resource resource = resolver.getResource(componentNodePath);
            Resource fieldIdNode = resource.getChild(fieldId);
            if(fieldIdNode != null){
                List<String> idListReferenceEntries = new ArrayList<>();
                for(Resource childResource : fieldIdNode.getChildren()){
                    ValueMap childResourceMap = childResource.getValueMap();
                    ObjectNode entrySkeleton = createEntrySkeleton(fieldId);
                    ObjectNode fieldsObject = (ObjectNode) entrySkeleton.get("fields");

                    for(JsonNode allowedField : allowedContentTypeFieldsSchema){
                        String allowedFieldId = allowedField.get("id").asText();
                        String allowedFieldType = allowedField.get("type").asText();
                        if(childResourceMap.containsKey(allowedFieldId)){
                            switch(allowedFieldType){
                                case "Symbol":
                                    handleSymbolField(fieldId, childResourceMap.get(allowedFieldId, String.class), locale, fieldsObject);
                                    break;
                                case "Boolean":
                                    handleBooleanField(fieldId, childResourceMap.get(allowedFieldId, Boolean.class), locale, fieldsObject);
                                    break;
                            }
                        }
                        Boolean isRequired = allowedField.get("required").asBoolean();
                        if(isRequired && !childResourceMap.containsKey(allowedFieldId)){
                            switch(allowedFieldType){
                                case "Symbol":
                                    String defaultText = allowedField.get("name").asText();
                                    handleSymbolField(fieldId, defaultText, locale, fieldsObject);
                                    break;
                                case "Boolean":
                                    handleBooleanField(fieldId, false, locale, fieldsObject);
                                    break;
                            }
                        }
                    }
                    contentfulEntryJsonArray.add(entrySkeleton);
                    idListReferenceEntries.add(entrySkeleton.get("sys").get("id").asText());
                }

                if(!idListReferenceEntries.isEmpty()){
                    ArrayNode entriesReferenceNode = mapper.createArrayNode();
                    ObjectNode localeNode = mapper.createObjectNode();
                    localeNode.putPOJO(locale, entriesReferenceNode);
                    for (String id : idListReferenceEntries) {
                        ObjectNode referenceEntry = mapper.createObjectNode();
                        ObjectNode entryInfoNode = mapper.createObjectNode();
                        entryInfoNode.put("type", "Link");
                        entryInfoNode.put("linkType", "Entry");
                        entryInfoNode.put("id", id);
                        referenceEntry.put("sys", entryInfoNode);
                        entriesReferenceNode.add(referenceEntry);
                    }
                    fieldsObj.putPOJO(fieldId, localeNode);
                }
            }
    }

    public void handleImageField(ResourceResolver resolver, String fieldId, String fieldValue, String locale, ObjectNode fieldsObj){
        Resource resource = resolver.getResource(fieldValue);
        Asset asset = resource.adaptTo(Asset.class);

        Rendition original = asset.getOriginal();
        InputStream stream = original.getStream();
        String mimeType = original.getMimeType();
        String fileName = original.getName();



        try {
            CMAClient client = new CMAClient.Builder()
                    .setAccessToken("oLOudKvWcqx5WD9h3on3MUN5GdUuLJV9Jj-fx7S0s6I")
                    .build();

            CMAUpload upload = client.uploads().create(stream);
            String assetId = upload.getId();

            CMAAsset contentfulAsset = new CMAAsset();
            contentfulAsset.getFields()
                    .setTitle("en-US", "AEM Migrated Asset")
                    .setDescription("en-US", "Uploaded from AEM via Migration Script");

            CMAAssetFile file = new CMAAssetFile()
                    .setFileName(fileName)
                    .setContentType(mimeType)
                    .setUploadFrom(new CMALink(CMAType.Upload).setId(upload.getId()));

            contentfulAsset.getFields().setFile("en-US", file);

            CMAAsset createdAsset = client.assets().create("bccdmjw57h3k", "master", contentfulAsset);

            client.assets().process(createdAsset, "en-US");

        } catch (IOException e) {
            throw new RuntimeException(e);
        }catch(Exception exp){
            throw new RuntimeException(exp);
        }



//        CloseableHttpClient httpClient = HttpClients.createDefault();
//        String uploadUrl = "https://upload.contentful.com/spaces/bccdmjw57h3k/uploads";
//        String token = "oLOudKvWcqx5WD9h3on3MUN5GdUuLJV9Jj-fx7S0s6I";
//        HttpPost uploadRequest = new HttpPost(uploadUrl);
//        uploadRequest.setHeader("Authorization", "Bearer " + token);
//        uploadRequest.setEntity(new InputStreamEntity(stream, ContentType.create(mimeType)));
//
//        try {
//            HttpResponse response = httpClient.execute(uploadRequest);
//            int statusCode = response.getStatusLine().getStatusCode();
//            String responseString = EntityUtils.toString(response.getEntity());
//        } catch (IOException e) {
//            throw new RuntimeException(e);
//        }

    }

    public void mapAemJsonToContentfulJson(ResourceResolver resolver, String locale, JsonNode fieldDef, ObjectNode componentUsage, ObjectNode fieldsObj, ArrayNode contentfulEntryJsonArray) throws LoginException {
        String fieldId = fieldDef.get("id").asText();
        String fieldType = fieldDef.get("type").asText();
        JsonNode authoredData = componentUsage.get("authoredData");
        JsonNode aemValue = authoredData.get(fieldId);

        switch (fieldType) {
            case "Symbol":
                handleSymbolField(fieldId, aemValue.asText(), locale, fieldsObj);
                break;
            case "Boolean":
                handleBooleanField(fieldId, aemValue.asBoolean(), locale, fieldsObj);
                break;
            case "Link":
                if(aemValue.asText().startsWith("/content/dam")){
                    handleImageField(resolver, fieldId, aemValue.asText(), locale, fieldsObj);
                }
                break;
            case "Array":
                //Multi field to Multi Reference Mapping
                //Find content type id of which type of entries are allowed in Multi reference field
                boolean hasComposite = fieldDef.has("composite");

                ObjectNode linkedEntriesData = mapper.createObjectNode(); // ObjectNode used to manage fieldId along with all of its values in component usage
                if (!hasComposite) {
                    ArrayNode validationsArray = (ArrayNode) fieldDef.get("items").get("validations");
                    ArrayNode allowedContentTypes = (ArrayNode) validationsArray.get(0).get("linkContentType");
                    JsonNode contentType = allowedContentTypes.get(0);

                    if (contentType.isTextual()) {
                        String allowedContentTypeId = contentType.asText();
                        //Get Schema for the allowed content type
                        ObjectNode allowedContentTypeSchema = componentSchemaMap.get(allowedContentTypeId);
                        ArrayNode allowedContentTypeFields = (ArrayNode) allowedContentTypeSchema.get("fields");
                        for (JsonNode field : allowedContentTypeFields) {
                            String id = field.get("id").asText();
                            if (authoredData.has(id)) {
                                linkedEntriesData.put(id, authoredData.get(id));

                            }
                        }
                    }
                    //linkedEntriesData = {"occupations" : ["Influencer", "Writer"] , }
                    List<String> linkedEntriesIdList = new ArrayList<>();
                    if (!linkedEntriesData.isEmpty()) {
                        //Create new Entries corresponding to each linked Entry
                        //aemValue.size() -> 2
                        String linkedEntriesClassName = ((POJONode) aemValue).getPojo().getClass().getName();
                        int linkedEntriesCount =
                                "[Ljava.lang.String;".equals(linkedEntriesClassName)
                                        ? ((String[]) ((POJONode) aemValue).getPojo()).length
                                        : 1;
                        for (int i = 0; i < linkedEntriesCount; i++) {
                            ObjectNode linkedEntry = createEntrySkeleton(contentType.asText());
                            ObjectNode linkedEntryFields = (ObjectNode) linkedEntry.get("fields");
                            int finalI = i;
                            linkedEntriesData.fields().forEachRemaining(node -> {
                                ObjectNode innerLocaleNode = mapper.createObjectNode();
                                String nodeValue = ((POJONode) node.getValue()).getPojo().getClass().getName().equals("java.lang.String") ? ((String) ((POJONode) node.getValue()).getPojo()) : ((String[]) ((POJONode) node.getValue()).getPojo())[finalI];
                                innerLocaleNode.put(locale, nodeValue);
                                linkedEntryFields.put(node.getKey(), innerLocaleNode);
                            });
                            String linkedEntryId = linkedEntry.get("sys").get("id").asText();
                            linkedEntriesIdList.add(linkedEntryId);
                            contentfulEntryJsonArray.add(linkedEntry);
                        }
                    }

                    //Add the Ids of linked Entries into parent entry field
                    if (!linkedEntriesIdList.isEmpty()) {
                        ArrayNode entriesReferenceNode = mapper.createArrayNode();
                        ObjectNode localeNode = mapper.createObjectNode();
                        localeNode.putPOJO(locale, entriesReferenceNode);
                        for (String id : linkedEntriesIdList) {
                            ObjectNode referenceEntry = mapper.createObjectNode();
                            ObjectNode entryInfoNode = mapper.createObjectNode();
                            entryInfoNode.put("type", "Link");
                            entryInfoNode.put("linkType", "Entry");
                            entryInfoNode.put("id", id);
                            referenceEntry.put("sys", entryInfoNode);
                            entriesReferenceNode.add(referenceEntry);
                        }
                        fieldsObj.putPOJO(contentType.asText(), localeNode);
                    }
                }
                else{
                    //composite true case
                    handleCompositeTrueMultiReference(resolver, locale, componentUsage, fieldsObj, fieldDef, contentfulEntryJsonArray);
                }
                break;
        }
    }


    //componentUsage - Component Usage Json AEM
    //contentfulEntryJsonArray - Array that contain json for all contentful entries which will be created in the method
    //locale - Locale of data which is entered in the contentful entry.
    //convert AEM Component usage Json into Contentful Json and store in contentfulEntryJsonArray.
    @Override
    public void toContentfulEntry(ResourceResolver resolver, ObjectNode componentUsage, ArrayNode contentfulEntryJsonArray, String locale) {
        String componentPath = componentUsage.get("componentPath").asText();
        String contentTypeName = componentPath.substring(componentPath.lastIndexOf('/') + 1);
        componentSchemaMap = contentfulTransformService.getComponentToSchemaMap();
        ObjectNode contentTypeJson = componentSchemaMap.get(contentTypeName);
        String contentTypeId = contentTypeJson
                .get("sys")
                .get("id")
                .asText();

        ObjectNode entry = createEntrySkeleton(contentTypeId);
        ObjectNode fieldsObj = (ObjectNode) entry.get("fields");

        //Map Authored Data to field
        JsonNode authoredData = componentUsage.get("authoredData");
        ArrayNode fields = (ArrayNode) contentTypeJson.get("fields");

        for (JsonNode fieldDef : fields) {
            String fieldId = fieldDef.get("id").asText();
            String fieldType = fieldDef.get("type").asText();
            boolean isRequired = fieldDef.get("required").asBoolean();
            boolean hasComposite = fieldDef.has("composite");

            if (isRequired && !authoredData.has(fieldId)) {
                switch (fieldType) {
                    case "Symbol":
                        handleSymbolField(fieldId, fieldDef.get("name").asText(), locale, fieldsObj);
                        break;

                    case "Boolean":
                        handleDefaultBooleanValue(fieldId, locale, fieldDef, fieldsObj);
                        break;
                }

            }

            if (!authoredData.has(fieldId) && !hasComposite) continue;

//            JsonNode aemValue = authoredData.get(fieldId);

            try{
                mapAemJsonToContentfulJson(resolver, locale, fieldDef, componentUsage, fieldsObj, contentfulEntryJsonArray);
            } catch (LoginException e) {
                throw new RuntimeException(e);
            }


        }

        contentfulEntryJsonArray.add(entry);
    }
}
