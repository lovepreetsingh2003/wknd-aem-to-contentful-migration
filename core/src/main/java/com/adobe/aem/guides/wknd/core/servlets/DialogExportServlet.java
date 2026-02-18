package com.wknd.core.servlets;

import com.adobe.aem.guides.wknd.core.services.ContentfulEntryTransformService;
import com.adobe.aem.guides.wknd.core.services.ContentfulTransformService;
import com.day.cq.search.PredicateGroup;
import com.day.cq.search.Query;
import com.day.cq.search.QueryBuilder;
import com.day.cq.search.result.Hit;
import com.day.cq.search.result.SearchResult;
import com.day.cq.wcm.api.Page;
import com.day.cq.wcm.api.PageManager;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.apache.sling.api.SlingHttpServletRequest;
import org.apache.sling.api.SlingHttpServletResponse;
import org.apache.sling.api.resource.Resource;
import org.apache.sling.api.resource.ResourceResolver;
import org.apache.sling.api.servlets.SlingSafeMethodsServlet;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;

import javax.jcr.Session;
import javax.servlet.Servlet;
import javax.servlet.ServletException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Component(
        service = Servlet.class,
        property = {
                "sling.servlet.paths=/bin/export/dialogs",
                "sling.servlet.methods=GET"
        },
        immediate = true
)
public class DialogExportServlet extends SlingSafeMethodsServlet {

    private static final String COMPONENTS_ROOT = "/apps/wknd/components";

    private final ObjectMapper mapper = new ObjectMapper();

    @Reference
    private ContentfulTransformService contentfulTransformService;

    @Reference
    private ContentfulEntryTransformService contentfulEntryTransformService;

    @Reference
    private QueryBuilder queryBuilder;

    @Override
    protected void doGet(SlingHttpServletRequest request,
                         SlingHttpServletResponse response)
            throws ServletException, IOException {

        ResourceResolver resolver = request.getResourceResolver();
        Resource componentsRoot = resolver.getResource(COMPONENTS_ROOT);

        ArrayNode aemComponentArray = mapper.createArrayNode();
        ArrayNode aemComponentUsageArray = mapper.createArrayNode();
        ObjectNode contentfulJson = mapper.createObjectNode();
        ArrayNode contentfulContentTypeJsonArray = mapper.createArrayNode();
        ArrayNode contentfulEntryJsonArray = mapper.createArrayNode();

        //Creating Json related to AEM
        if (componentsRoot != null) {
            traverseComponents(componentsRoot, aemComponentArray);
        }

        //Creating Contentful related Json
        if(!aemComponentArray.isEmpty()){
            aemComponentArray.forEach((obj) -> {
                convertJsonToContentful(obj, contentfulContentTypeJsonArray);
            });
        }
//        Map<String, ObjectNode> componentToSchemaMap = contentfulTransformService.getComponentToSchemaMap();
        contentfulJson.putPOJO("contentTypes", contentfulContentTypeJsonArray);

        //Creating Json related to Component Usages in AEM
        if(!aemComponentArray.isEmpty()){
            aemComponentArray.forEach((obj) -> {
                collectComponentUsages(obj, aemComponentUsageArray, resolver);
            });
        }

        //Creating Contentful Entry Json from AEM Component Usage Json
        if(!aemComponentUsageArray.isEmpty()){
            aemComponentUsageArray.forEach(obj -> {
                contentfulEntryTransformService.toContentfulEntry(resolver, (ObjectNode) obj, contentfulEntryJsonArray, "en-US");
            });
        }
        contentfulJson.putPOJO("entries", contentfulEntryJsonArray);


        // Download response headers
        response.setContentType("application/json");
        response.setHeader(
                "Content-Disposition",
                "attachment; filename=wknd-component-dialogs.json"
        );

        response.getWriter().write(
                mapper.writerWithDefaultPrettyPrinter()
                        .writeValueAsString(contentfulJson)
        );
    }

    public static void deepMerge(ObjectNode target, ObjectNode source) {

        // do not merge if resource is hidden
        if (target.has("sling:hideResource")
                && target.get("sling:hideResource").asBoolean()) {
            return;
        }

        source.fields().forEachRemaining(entry -> {

            String fieldName = entry.getKey();
            JsonNode sourceValue = entry.getValue();

            if (target.has(fieldName)
                    && target.get(fieldName).isObject()
                    && sourceValue.isObject()) {

                deepMerge((ObjectNode) target.get(fieldName),
                        (ObjectNode) sourceValue);

            } else {
                target.set(fieldName, sourceValue);
            }
        });
    }

    //Finding all the component instances and converting to Json
    private void collectComponentUsages(JsonNode componentObj, ArrayNode aemComponentUsageArray, ResourceResolver resolver){
        String componentPath = componentObj.get("componentPath").asText();
        String resourceType = componentPath.replaceFirst("^/apps/", "");

        Map<String, String> params = new HashMap<>();
        params.put("path", "/content");
        params.put("type", "nt:unstructured");
        params.put("property", "sling:resourceType");
        params.put("property.value", resourceType);
        params.put("p.limit", "-1");

        Query query = queryBuilder.createQuery(
                PredicateGroup.create(params),
                resolver.adaptTo(Session.class)
        );

        SearchResult result = query.getResult();

        PageManager pageManager = resolver.adaptTo(PageManager.class);

        for (Hit hit : result.getHits()) {
            try {
                Resource componentRes = resolver.getResource(hit.getPath());
                if (componentRes == null) continue;

                ObjectNode usageObj = mapper.createObjectNode();
                usageObj.put("componentPath", componentPath);
                usageObj.put("resourceType", resourceType);
                usageObj.put("componentNodePath", componentRes.getPath());

                Page containingPage = pageManager != null ? pageManager.getContainingPage(componentRes) : null;
                usageObj.put("pagePath", containingPage != null ? containingPage.getPath() : "");

                // authored properties
                ObjectNode propsNode = mapper.createObjectNode();
                componentRes.getValueMap().forEach((k, v) -> {
                    if (!k.startsWith("jcr:") && !k.startsWith("cq:")) {
                        propsNode.putPOJO(k, v);
                    }
                });

                usageObj.set("authoredData", propsNode);

                aemComponentUsageArray.add(usageObj);

            } catch (Exception e) {
                // ignore failed hit
            }
        }
    }

    // Converting AEM Json to Contentful Json using Service
    private void convertJsonToContentful(JsonNode object, ArrayNode contentfulJsonArray){
        String componentPath = object.get("componentPath").asText();
        String componentName = componentPath.substring(componentPath.lastIndexOf('/') + 1);
        ObjectNode aemDialogJson = (ObjectNode) object.get("dialog");
        ArrayNode contentfulContentType = contentfulTransformService.transform(componentName, aemDialogJson);
        for(JsonNode obj : contentfulContentType){
            contentfulJsonArray.add(obj);
        }
    }

    //Traversing all the components to create AEM Related Json
    private void traverseComponents(Resource resource, ArrayNode resultArray) {
        ResourceResolver resolver = resource.getResourceResolver();
        Resource dialog = findDialogResource(resource);
        //two json dialog json and inheritedDialogJson
        Resource inheritedDialog = null;
        if(resource.getChild("cq:dialog") != null && resource.getResourceSuperType() != null){
            //Get inherited Dialog Json
            String superTypePath = resource.getResourceSuperType();
            if(superTypePath.startsWith("/")){
                //absolute path
                inheritedDialog = findDialogResource(resolver.getResource(superTypePath));
            }else{
                //relative path
                Resource appsRelativePathResource = resolver.getResource("/apps/" + superTypePath);
                if(appsRelativePathResource != null){
                    inheritedDialog = findDialogResource(appsRelativePathResource);
                }else{
                    Resource libsRelativePathResource = resolver.getResource("/libs/" + superTypePath);
                    if(libsRelativePathResource != null){
                        inheritedDialog = findDialogResource(libsRelativePathResource);
                    }
                }
            }
        }
        if (dialog != null) {
            ObjectNode dialogJson = mapper.createObjectNode();
            dialogJson.put("componentPath", resource.getPath());
            dialogJson.put("dialogPath", dialog.getPath());
            ObjectNode dialogNode = serializeResource(dialog);
            if(inheritedDialog != null){
                ObjectNode inheritDialogNode = serializeResource(inheritedDialog);
                deepMerge(dialogNode, inheritDialogNode);
            }
            dialogJson.set("dialog", dialogNode);
            resultArray.add(dialogJson);
        }

        for (Resource child : resource.getChildren()) {
            traverseComponents(child, resultArray);
        }
    }

    //Finding Dialog node of all the components -> using /apps/ /libs/ fallbacks
    private Resource findDialogResource(Resource componentResource) {
//        List<Resource> resourceList = new ArrayList<>();
        ResourceResolver resolver = componentResource.getResourceResolver();

        int maxDepth = 10;

        Resource current = componentResource;
//        if(current.getChild("cq:dialog") != null && current.getResourceSuperType() != null){
//            //Case when beth dialog and Resource Super Type Exists
//            Resource dialog = current.getChild("cq:dialog");
//            resourceList.add(dialog);
//            //Change current to super type resource
//            String superType = current.getResourceSuperType();
//            if(superType.startsWith("/")){
//                current = resolver.getResource(superType);
//            }else{
//                current = resolver.getResource("/apps/" + superType);
//                if(current == null){
//                    current = resolver.getResource("/libs/" + superType);
//                }
//            }
//        }

        while (current != null && maxDepth-- > 0) {

            // 1) Check direct cq:dialog
            Resource dialog = current.getChild("cq:dialog");
            if (dialog != null) {
                return dialog;
//                resourceList.add(dialog);
//                break;
            }

            // 2) Follow sling:resourceSuperType chain
            String superType = current.getResourceSuperType();
            if (superType == null || superType.trim().isEmpty()) {
                return null;
            }

            Resource superRes;

            // 3) Resolve absolute or relative
            if (superType.startsWith("/")) {
                superRes = resolver.getResource(superType);
            } else {
                superRes = resolver.getResource("/apps/" + superType);
                if (superRes == null) {
                    superRes = resolver.getResource("/libs/" + superType);
                }
            }

            current = superRes;
        }
        return null;
//        return resourceList;
    }


    // Function to convert the dialog data into Json
    private ObjectNode serializeResource(Resource resource) {
        ObjectNode node = mapper.createObjectNode();

        resource.getValueMap().forEach((key, value) -> {
            if (!key.startsWith("jcr:")) {
                node.putPOJO(key, value);
            }
        });

        ObjectNode childrenNode = mapper.createObjectNode();
        for (Resource child : resource.getChildren()) {
            childrenNode.set(child.getName(), serializeResource(child));
        }

        if (childrenNode.size() > 0) {
            node.set("children", childrenNode);
        }

        return node;
    }
}
