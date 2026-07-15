package com.ingredion.core.services.asset.impl;

import com.day.cq.commons.jcr.JcrUtil;
import com.day.cq.dam.api.Asset;
import com.day.cq.dam.commons.util.DamUtil;
import com.day.cq.replication.ReplicationActionType;
import com.day.cq.replication.ReplicationException;
import com.day.cq.replication.Replicator;
import com.day.cq.search.Predicate;
import com.day.cq.search.PredicateGroup;
import com.day.cq.search.Query;
import com.day.cq.search.QueryBuilder;
import com.day.cq.search.result.Hit;
import com.day.cq.search.result.SearchResult;

import static com.day.cq.dam.api.DamConstants.NT_DAM_ASSET;
import static com.day.cq.search.eval.PathPredicateEvaluator.PATH;
import static com.day.cq.search.eval.RangePropertyPredicateEvaluator.PROPERTY;
import static com.day.cq.search.eval.JcrPropertyPredicateEvaluator.VALUE;

import static com.ingredion.core.services.constants.IngredionImporterConstants.PATH_SDS;
import static com.ingredion.core.services.constants.IngredionImporterConstants.PATH_TECHNICAL_DOCUMENTS;
import static com.ingredion.core.services.constants.IngredionImporterConstants.PROPERTY_DOCUMENT_TYPE_ID;
import static com.ingredion.core.services.constants.IngredionImporterConstants.PROPERTY_ID;
import static com.ingredion.core.services.constants.IngredionImporterConstants.PROPERTY_LANGUAGE_CODE;
import static com.ingredion.core.services.constants.IngredionImporterConstants.PROPERTY_LAST_MODIFIED;
import static com.ingredion.core.services.constants.IngredionImporterConstants.PROPERTY_PRODUCT_IDS;
import static com.ingredion.core.services.constants.IngredionImporterConstants.PROPERTY_PRODUCT_NAME;
import static com.ingredion.core.services.constants.IngredionImporterConstants.PROPERTY_PRODUCT_NUMBER;
import static org.apache.sling.jcr.resource.api.JcrResourceConstants.NT_SLING_ORDERED_FOLDER;

import com.ingredion.core.services.asset.IngredionAssetManager;
import com.ingredion.core.services.product.ProductManager;
import com.ingredion.core.services.sds.models.Sds;
import com.ingredion.core.services.sharepoint.IngredionSharePointService;
import com.ingredion.core.services.taxonomy.models.*;

import org.apache.sling.api.resource.*;
import org.apache.sling.event.jobs.JobManager;
import org.apache.sling.jcr.resource.api.JcrResourceConstants;
import org.apache.sling.models.annotations.Via;
import org.apache.sling.models.annotations.injectorspecific.Self;
import org.osgi.service.component.annotations.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.jcr.RepositoryException;
import javax.jcr.Session;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;


@Component(service = IngredionAssetManager.class, immediate = true)
public class DefaultIngredionAssetManager  implements IngredionAssetManager {
    private static final Logger LOG = LoggerFactory.getLogger(DefaultIngredionAssetManager.class);
    public static final String JOB_TOPIC = "com/ingredion/aem/asset-upload";

    @Reference
    JobManager jobManager;
    @Reference
    private ResourceResolverFactory resourceResolverFactory;
    private ResourceResolver resourceResolver;
    @Reference
    private QueryBuilder queryBuilder;
    private SearchResult searchResult;
    @Self
    @Via("resource")
    private Resource resource;

    @Reference
    private transient ProductManager productPageManager;
    
    @Reference
    private Replicator replicator;

    @Override
    public Resource getAssetFolder(String parentPath, String name) {
        resourceResolver.refresh();

        Resource parentFolder = resourceResolver.getResource(parentPath);
        if (parentFolder == null) {
            LOG.warn("Parent folder not found at path: {}", parentPath);
            return null;
        }
        
        Resource assetFolder = parentFolder.getChild(name);

        if (assetFolder == null) {
            try {
                assetFolder = resourceResolver.create(parentFolder, name, Collections.emptyMap());
                resourceResolver.commit();
            } catch (PersistenceException e) {
                LOG.error("Could not create asset folder", e);
            }
        }
        return assetFolder;
    }



    @Override
    public Resource getAssetFolder(String parentPath, Region region) {
        resourceResolver.refresh();
        Resource parentFolder = resourceResolver.getResource(parentPath);
        if (parentFolder == null) {
            createTechnicalDocumentsAssetFolder();
            // Try to get the parent folder again after creating it
            parentFolder = resourceResolver.getResource(parentPath);
            // If still null, return null
            if (parentFolder == null) {
                LOG.warn("Parent folder not found at path: {}", parentPath);
                return null;
            }
        }
        LOG.info("Technical document root path {} ", parentFolder.getPath());
        Resource assetFolder = parentFolder.getChild(region.getName());
        if (assetFolder == null) {
            Map<String, Object> props = Collections.singletonMap("jcr:title", region.getTitle());
            try {
               assetFolder = resourceResolver.create(parentFolder, region.getName(), props);
                resourceResolver.commit();
            } catch (PersistenceException e) {
                LOG.error("Could not create asset folder for region", e);
            }
        }
        return assetFolder;
    }

    @Override
    public List<Resource> findAllAssetFolders(String parentPath) {
        resourceResolver.refresh();
        Resource root = resourceResolver.getResource(parentPath);
        return root == null ? Collections.emptyList() : recursivelyFindAssetFolders(root);
    }

    @Override
    public List<Resource> findAllAssets(String parentPath) {
        return findAllAssetFolders(parentPath).stream()
                .flatMap(folder -> {
                    List<Resource> assets = new ArrayList<>();
                    for (Resource child : folder.getChildren()) {
                        if (NT_DAM_ASSET.equals(child.getResourceType())) {
                            assets.add(child);
                        }
                    }
                    return assets.stream();
                })
                .collect(Collectors.toList());
    }

    @Override
    public Asset createOrUpdateAsset(Resource assetFolder, String fileName, String url,
                                     Map<String, Object> properties, Integer id,String importOption) {
        resourceResolver.refresh();
       Asset asset = null;
        LOG.info(" Creating or Updating assets ");
        try {
            String assetPath = assetFolder.getPath() + "/" + fileName;
            Map<String, Object> jobProps = new HashMap<>();
            url = url.replace("'", "%27");
            if (url.contains("#")) {
                url = url.replace("#", "%23").replace(" ", "%20");
            }
            LOG.info("URL after encoding: {}", url);
            jobProps.put("assetPath", assetPath);
            jobProps.put("fileName", fileName);
            jobProps.put("url", url);
            jobProps.put("id", id);
            jobProps.put("properties", properties);
            jobProps.put("importOption", importOption);
            jobManager.addJob(JOB_TOPIC, jobProps);

        } catch (Exception e) {
            LOG.error("Failed to create or update asset", e);
        }
        return asset;
    }


    @Override
    public List<TechnicalDocumentAsset> getTechnicalDocumentAssets(Region region) {
        resourceResolver.refresh();

        
        List<TechnicalDocumentAsset> technicalDocumentAssets = new ArrayList<>();

        List<Product> products = productPageManager.getProducts(region);
        List<DocumentType> documentTypes = productPageManager.getDocumentTypes(region);
        Resource regionFolder = resourceResolver.getResource(PATH_TECHNICAL_DOCUMENTS + "/" + region.getName());

        if (regionFolder != null) {
            Iterator<Asset> assets = DamUtil.getAssets(regionFolder);
            while (assets.hasNext()) {
                Asset asset = assets.next();
                technicalDocumentAssets.add(getTechnicalDocumentAsset(region, asset, products, documentTypes));
            }
        }

        return technicalDocumentAssets;
    }
    @Override
    public Map<Integer , TechnicalDocumentAsset> getTechnicalDocumentAssetsCon(Region region) {
        resourceResolver.refresh();
        
        Map<Integer , TechnicalDocumentAsset> technicalDocumentAssets = new HashMap<Integer, TechnicalDocumentAsset>();

        List<Product> products = productPageManager.getProducts(region);
        List<DocumentType> documentTypes = productPageManager.getDocumentTypes(region);
        Resource regionFolder = resourceResolver.getResource(PATH_TECHNICAL_DOCUMENTS + "/" + region.getName());

        if (regionFolder != null) {
            Iterator<Asset> assets = DamUtil.getAssets(regionFolder);
            while (assets.hasNext()) {
                Asset asset = assets.next();
                TechnicalDocumentAsset technicalDocumentAsset =  getTechnicalDocumentAsset(region, asset, products, documentTypes);
                technicalDocumentAssets.put(technicalDocumentAsset.getId(),technicalDocumentAsset);
            }
        }

        return technicalDocumentAssets;
    }
    
    @Override
    public List<TechnicalDocumentAsset> getTechnicalDocumentAssets(final Region region, Integer productId) {
        resourceResolver.refresh();
        Resource regionFolder = resourceResolver.getResource(PATH_TECHNICAL_DOCUMENTS + "/" + region.getName());
        List<TechnicalDocumentAsset> technicalDocumentAssets = new ArrayList<>();

        List<Product> products = productPageManager.getProducts(region);
        List<DocumentType> documentTypes = productPageManager.getDocumentTypes(region);
        if (regionFolder != null) {
            String PROPERTY_PRODUCTIDS = "jcr:content/metadata/ingredion:productIds";
            String PATH_TECHDOC = regionFolder.getPath();
            String PRODUCT_ID = String.valueOf(productId);

            PredicateGroup predicateGroup = new PredicateGroup();
            predicateGroup.add(new Predicate(PATH).set(PATH, PATH_TECHDOC));
            predicateGroup.add(new Predicate("type").set("type", "dam:Asset"));
            predicateGroup.add(new Predicate(PROPERTY).set(PROPERTY, PROPERTY_PRODUCTIDS).set(VALUE, PRODUCT_ID));
            LOG.info("-----predicateGroup is printing {}", predicateGroup);

            Query query = queryBuilder.createQuery(predicateGroup, resourceResolver.adaptTo(Session.class));
            query.setStart(0);
            query.setHitsPerPage(100);
            SearchResult searchResult = query.getResult();

            LOG.info("-------query printing for TECHDOC {}", query);
            LOG.info("---------------searchResult.getHits().size() for TECHDOC {}", searchResult.getHits().size());

            for (Hit hit : searchResult.getHits()) {
                try {
                    String path = hit.getPath();
                    LOG.info("-------path printing for TECHDOC {}", path);
                    Resource rs = resourceResolver.getResource(path);
                    if (rs != null) {
                        Asset asset = rs.adaptTo(Asset.class);
                        if (asset != null) {
                            technicalDocumentAssets.add(getTechnicalDocumentAsset(region, asset, products, documentTypes));
                        }
                    }
                } catch (Exception e) {
                    LOG.error("Error processing technical document hit at path {}",
                            e.getMessage(), e);
                }
            }
        }

        return technicalDocumentAssets;
    }
    @Override
    public List<Asset> getTechnicalDocuments(final Region region, Integer productId, List<String> assetIds) {
        resourceResolver.refresh();
        Resource regionFolder = resourceResolver.getResource(PATH_TECHNICAL_DOCUMENTS + "/" + region.getName());
      List<Asset> assets = new ArrayList<>();

        List<String> documentTypes = productPageManager.getDocumentTypes(region).stream().map(d->d.getDisplayName()).collect(Collectors.toList());
        LOG.info("documentTypes list :{}", documentTypes);

        if (regionFolder != null) {
            String PROPERTY_PRODUCTIDS = "jcr:content/metadata/ingredion:productIds";
            String PATH_TECHDOC = regionFolder.getPath();
            String PRODUCT_ID = String.valueOf(productId);

            Map<String, String> predicates = new HashMap<>();
            predicates.put("path", PATH_TECHDOC);
            predicates.put("type", "dam:Asset");
            predicates.put("property", "jcr:content/metadata/ingredion:productIds");
            predicates.put("property.value", String.valueOf(productId));

            if (assetIds != null && !assetIds.isEmpty()) {
                int i = 1;
                for (String doc : assetIds) {
                    if (assetIds.size() == 1) {
                        predicates.put("1_property", "jcr:content/metadata/ingredion:id");
                        predicates.put("1_property.value", doc);
                    } else {
                        predicates.put("1_group." + i + "_property", "jcr:content/metadata/ingredion:id");
                        predicates.put("1_group." + i + "_property.value", doc);
                        predicates.put("1_group.p.or", "true");
                    }
                    i = i + 1;
                }
            }
            LOG.info("Query generated for getTechnicalDocuments() --- {}", predicates);

            Query query = queryBuilder.createQuery(PredicateGroup.create(predicates), resourceResolver.adaptTo(Session.class));
            query.setStart(0);
            query.setHitsPerPage(100);
            SearchResult searchResult = query.getResult();

            LOG.info("-------query printing for TECHDOC {}", query);
            LOG.info("---------------searchResult.getHits().size() for TECHDOC {}", searchResult.getHits().size());

            for (Hit hit : searchResult.getHits()) {
                try {
                    String path = hit.getPath();
                    LOG.info("-------path printing for TECHDOC {}", path);
                    Resource rs = resourceResolver.getResource(path);
                    Asset asset = rs.adaptTo(Asset.class);
                    Map<String, Object> metadataProperties = getMetadataProperties(asset);
                    Object docTypeObj = metadataProperties.getOrDefault(PROPERTY_DOCUMENT_TYPE_ID, "");
                    LOG.info("inside query of DefaultIngredionAssetManager docTYpeObj :{}" , docTypeObj);
                    String docType = docTypeObj != null ? docTypeObj.toString() : "";
                    LOG.info("inside query of DefaultIngredionAssetManager docType:{}" , docType);
                    LOG.info("documentTypes.contains(docType) value::{}",documentTypes.contains(docType));
                    if(null != asset && documentTypes.contains(docType)){
                        assets.add(asset);
                    }
                } catch (Exception e) {
                    LOG.error("Error processing technical document hit at path {}",
                            e.getMessage(), e);
                }
            }
        }

        return assets;
    }

    @Override
    public Long getTechnicalDocuments(final Region region, Integer productId) {
        resourceResolver.refresh();
        Resource regionFolder = resourceResolver.getResource(PATH_TECHNICAL_DOCUMENTS + "/" + region.getName());

        if (regionFolder != null) {
            String PATH_TECHDOC = regionFolder.getPath();

            Map<String, String> predicates = new HashMap<>();
            predicates.put("path", PATH_TECHDOC);
            predicates.put("type", "dam:Asset");
            predicates.put("property", "jcr:content/metadata/ingredion:productIds");
            predicates.put("property.value", String.valueOf(productId));

            LOG.info("Query generated for getTechnicalDocuments() --- {}", predicates);

            Query query = queryBuilder.createQuery(PredicateGroup.create(predicates), resourceResolver.adaptTo(Session.class));
            query.setStart(0);
            query.setHitsPerPage(100);
            return query.getResult().getTotalMatches();
        }
        return 0l;
    }

    @Override
    public List<SdsAsset> getSdsAssets() {
        // Ensure changes in the JCR are reflected
        resourceResolver.refresh();

        List<SdsAsset> assets = new ArrayList<>();

        Resource sdsRoot = resourceResolver.getResource(PATH_SDS);
        if (sdsRoot != null) {
            for (Resource localeFolder : sdsRoot.getChildren()) {
                Iterator<Asset> damAssets = DamUtil.getAssets(localeFolder);
                while (damAssets.hasNext()) {
                    Asset asset = damAssets.next();
                    assets.add(getSdsAsset(asset));
                }
            }
        }

        return assets;
    }

    @Override
    public List<Asset> getSdsAssetList(String productNumber, List<String> assetIds) {
        List<Asset> assets = new ArrayList<>();

        if (productNumber != null && !productNumber.isEmpty()) {
            String PROPERTY_PRODUCTNUMBER = "jcr:content/metadata/ingredion:productNumber";
            Map<String, String> predicates = new HashMap<>();

            predicates.put("path", PATH_SDS);
            predicates.put("type", "dam:Asset");
            predicates.put("property", PROPERTY_PRODUCTNUMBER);
            predicates.put("property.value", productNumber);
            if (assetIds != null && !assetIds.isEmpty()) {
                int i = 1;
                for (String doc : assetIds) {
                    if (assetIds.size() == 1) {
                        predicates.put("1_property", "jcr:content/metadata/ingredion:id");
                        predicates.put("1_property.value", doc);
                    } else {
                        predicates.put("1_group." + i + "_property", "jcr:content/metadata/ingredion:id");
                        predicates.put("1_group." + i + "_property.value", doc);
                        predicates.put("1_group.p.or", "true");
                    }
                    i = i + 1;
                }
            }

            Query query = queryBuilder.createQuery(PredicateGroup.create(predicates), resourceResolver.adaptTo(Session.class));            query.setStart(0);
            query.setHitsPerPage(100);
            SearchResult searchResult = query.getResult();

            LOG.info("----query  for getSdsAssetList{}", predicates);
            LOG.info("----query printing for SDS{}", query);
            LOG.info("---------------searchResult.getHits().size() for SDS{}", searchResult.getHits().size());

            for (Hit hit : searchResult.getHits()) {
                String path = null;
                try {
                    path = hit.getPath();
                } catch (RepositoryException e) {
                    throw new RuntimeException(e);
                }
                String newPath = path.replace("/jcr:content/metadata", "");
                LOG.debug("-------path printing for SDS{}-- newpath printing SDS-{} ", path, newPath);
                Resource rs = resourceResolver.getResource(newPath);
                if (rs != null) {
                    Asset asset = rs.adaptTo(Asset.class);
                    if (asset != null) {
                        assets.add(asset);
                    }
                }
            }
        }

        return assets;
    }

    @Override
    public Long getSdsAssetList(String productNumber) {
        if (productNumber != null && !productNumber.isEmpty()) {
            String PROPERTY_PRODUCTNUMBER = "jcr:content/metadata/ingredion:productNumber";
            Map<String, String> predicates = new HashMap<>();

            predicates.put("path", PATH_SDS);
            predicates.put("type", "dam:Asset");
            predicates.put("property", PROPERTY_PRODUCTNUMBER);
            predicates.put("property.value", productNumber);

            Query query = queryBuilder.createQuery(PredicateGroup.create(predicates), resourceResolver.adaptTo(Session.class));
            query.setStart(0);
            query.setHitsPerPage(100);
            return query.getResult().getTotalMatches();

        }
        return 0l;
    }

    @Override
    public List<SdsAsset> getSdsAssets(String productNumber) {
        List<SdsAsset> sdsAssetList = new ArrayList<>();

        if (productNumber != null && !productNumber.isEmpty()) {
            String PROPERTY_PRODUCTNUMBER = "jcr:content/metadata/ingredion:productNumber";
            PredicateGroup predicateGroup = new PredicateGroup();
            predicateGroup.add(new Predicate(PATH).set(PATH, PATH_SDS));
            predicateGroup.add(new Predicate("type").set("type", "dam:Asset"));
            predicateGroup.add(new Predicate(PROPERTY)
                    .set(PROPERTY, PROPERTY_PRODUCTNUMBER)
                    .set(VALUE, productNumber));

            Query query = queryBuilder.createQuery(predicateGroup, resourceResolver.adaptTo(Session.class));
            query.setStart(0);
            query.setHitsPerPage(100);
            SearchResult searchResult = query.getResult();

            LOG.debug("----predicateGroup is printing for SDS{}", predicateGroup);
            LOG.debug("----query printing for SDS{}", query);
            LOG.debug("---------------searchResult.getHits().size() for SDS{}", searchResult.getHits().size());

            List<Asset> assets = new ArrayList<>();
            for (Hit hit : searchResult.getHits()) {
                String path = null;
                try {
                    path = hit.getPath();
                } catch (RepositoryException e) {
                    throw new RuntimeException(e);
                }
                String newPath = path.replace("/jcr:content/metadata", "");
                LOG.debug("-------path printing for SDS{}-- newpath printing SDS-{} ", path, newPath);
                Resource rs = resourceResolver.getResource(newPath);
                if (rs != null) {
                    Asset asset = rs.adaptTo(Asset.class);
                    if (asset != null) {
                        assets.add(asset);
                    }
                }
            }

            for (Asset asset1 : assets) {
                SdsAsset sdsAsset = getSdsAsset(asset1);
                sdsAssetList.add(sdsAsset);
            }
        }

        return sdsAssetList;
    }
    @Override
    public void deleteAsset(Resource assetResource) {
        resourceResolver.refresh();
        try {
            resourceResolver.delete(assetResource);
            resourceResolver.commit();
        } catch (PersistenceException e) {
            LOG.error("Failed to delete asset at path '{}': {}",
                    assetResource != null ? assetResource.getPath() : "null", e.getMessage(), e);
        } catch (Exception e) {
            LOG.error("Unexpected error when deleting asset at path '{}': {}",
                    assetResource != null ? assetResource.getPath() : "null", e.getMessage(), e);
        }
    }
// replication
    
    @Override
    public boolean deleteAssetPublish(Resource assetResource) {
        resourceResolver.refresh();
        Session session = resourceResolver.adaptTo(Session.class);
        try {
        	LOG.info("pre deleteAsset Publish: {}", assetResource.getPath());
        	replicator.replicate(session, ReplicationActionType.DEACTIVATE, assetResource.getPath());
        	LOG.info("post deleteAsset Publish: {}", assetResource.getPath());
        } catch (ReplicationException e) {
            LOG.error("Failed to delete asset at path '{}': {}",
                    assetResource != null ? assetResource.getPath() : "null", e.getMessage(), e);
            return false;
        } catch (Exception e) {
            LOG.error("Unexpected error when deleting asset at path '{}': {}",
                    assetResource != null ? assetResource.getPath() : "null", e.getMessage(), e);
            return false;
        }
        return true;
    }
    // over
    @Override
    public void commit() {
        LOG.info("committing resolver");
        try {
            resourceResolver.commit();
        } catch (PersistenceException e) {
            LOG.error("Unexpected error when commiting resolver '{}': {}",e.getMessage(),e);

        }
    }

    @Override
    public void revert() {
        resourceResolver.revert();
    }
    @Activate
    public void activate() {
        Map<String, Object> param = new HashMap<>();
        param.put(ResourceResolverFactory.SUBSERVICE, "ingredionAssetManager");
        try {
            resourceResolver = resourceResolverFactory.getServiceResourceResolver(param);
        } catch (LoginException e) {
            LOG.error("Failed to obtain a service resource resolver for ingredionAssetManager", e);
        }
    }

    @Deactivate
    public void deactivate() {
        resourceResolver.close();
    }

    private List<Resource> recursivelyFindAssetFolders(Resource parentFolder) {
        List<Resource> assetFolders = new ArrayList<>();
        for (Resource child : parentFolder.getChildren()) {
            if (NT_SLING_ORDERED_FOLDER.equals(child.getResourceType())) {
                assetFolders.add(child);
                assetFolders.addAll(recursivelyFindAssetFolders(child));
            }
        }
        return assetFolders;
    }

    private SdsAsset getSdsAsset(Asset asset) {
        Map<String, Object> metadataProperties = getMetadataProperties(asset);

        // Parse ID safely
        Integer id = null;
        Object idObj = metadataProperties.get(PROPERTY_ID);
        if (idObj instanceof Integer) {
            id = (Integer) idObj;
        } else if (idObj != null) {
            try {
                id = Integer.valueOf(idObj.toString());
            } catch (NumberFormatException e) {
                LOG.error("Invalid ID format in metadataProperties: {} (value: {})", PROPERTY_ID, idObj, e);
            }
        }

        // Default to empty string if property missing
        String productName = String.valueOf(metadataProperties.getOrDefault(PROPERTY_PRODUCT_NAME, ""));
        String productNumber = String.valueOf(metadataProperties.getOrDefault(PROPERTY_PRODUCT_NUMBER, ""));
        String languageCode = String.valueOf(metadataProperties.getOrDefault(PROPERTY_LANGUAGE_CODE, ""));

        // lastModified as Calendar
        Calendar lastModified = null;
        Object lastModifiedObj = metadataProperties.get(PROPERTY_LAST_MODIFIED);
        if (lastModifiedObj instanceof Calendar) {
            lastModified = (Calendar) lastModifiedObj;
        }

        Sds sds = new Sds(id, productNumber, productName, languageCode, lastModified);
        return new SdsAsset(asset, sds);
    }
    private TechnicalDocumentAsset getTechnicalDocumentAsset(
            Region region, Asset asset, List<Product> products, List<DocumentType> documentTypes) {

        Map<String, Object> metadataProperties = getMetadataProperties(asset);

        Integer id = null;
        String docType = null;
        DocumentType documentType = null;
        String languageCode = "";
        String productNumber = "";

        try {
            Object idObj = metadataProperties.get(PROPERTY_ID);
            if (idObj instanceof Integer) {
                id = (Integer) idObj;
            } else if (idObj != null) {
                try {
                    id = Integer.valueOf(idObj.toString());
                } catch (NumberFormatException e) {
                    LOG.error("ID is not a valid integer: {}", idObj, e);
                }
            }

            Object docTypeObj = metadataProperties.getOrDefault(PROPERTY_DOCUMENT_TYPE_ID, "");
            LOG.info("docTypeObj:{}",docTypeObj);
            docType = docTypeObj != null ? docTypeObj.toString() : "";
            LOG.info("docType:{}",docType);
            for (DocumentType doc : documentTypes) {
                LOG.info("DocmentType display name : {}", doc.getDisplayName());
                if (null != doc.getDisplayName() && doc.getDisplayName().equals(docType)){
                    documentType = doc;
                    LOG.info("documentType:{}",documentType);
                    break;
                }
            }
           /*
             // Fallback: if no taxonomy match found, preserve raw metadata value
            if (documentType == null && docType != null && !docType.trim().isEmpty()) {
                LOG.warn("No taxonomy match for documentType '{}' on asset {} - using raw metadata as fallback", docType, asset.getPath());
                documentType = new DocumentType(null, docType, null, null, docType, false, false);
            }
                */
            Object languageObj = metadataProperties.getOrDefault(PROPERTY_LANGUAGE_CODE, "");
            languageCode = languageObj != null ? languageObj.toString() : "";

            Object prodNumObj = metadataProperties.getOrDefault(PROPERTY_PRODUCT_NUMBER, "");
            productNumber = prodNumObj != null ? prodNumObj.toString() : "";

        } catch (Exception e) {
            LOG.error("Exception while getting metadata properties ({}): {}", metadataProperties,  e);
        }

        LOG.info(" id-{}, documentTypeId-{}, documentType-{}", id, docType, documentType);

        // lastModified
        Calendar lastModified = null;
        Object lastModifiedObj = metadataProperties.get(PROPERTY_LAST_MODIFIED);
        if (lastModifiedObj instanceof Calendar) {
            lastModified = (Calendar) lastModifiedObj;
        }

        // productIds and filtering
        Set<Integer> productIds = new HashSet<>();
        String[] productIdsObj = (String[]) metadataProperties.getOrDefault(PROPERTY_PRODUCT_IDS, new String[0]);
            for(String pIdObj : productIdsObj){
                productIds.add(Integer.valueOf(pIdObj));
            }

        List<Product> productsForTechnicalDocument = new ArrayList<>();
        for (Product product : products) {
            if (productIds.contains(product.getId())) {
                productsForTechnicalDocument.add(product);
            }
        }

        TechnicalDocument technicalDocument = new TechnicalDocument(
                id,
                asset.getName(),
                lastModified,
                documentType,
                true,
                true,
                productsForTechnicalDocument,
                asset.getPath(),
                languageCode,
                productNumber
        );

        return new TechnicalDocumentAsset(asset, technicalDocument);
    }

    private ValueMap getMetadataProperties(Asset asset) {
        if (asset == null) {
            LOG.warn("Null asset passed to getMetadataProperties");
            return ValueMap.EMPTY;
        }
        
        Resource metadataNode = asset.adaptTo(Resource.class);
        if (metadataNode == null) {
            LOG.warn("Asset could not be adapted to Resource: {}", asset.getPath());
            return ValueMap.EMPTY;
        }
        
        Resource jcrdataResource = metadataNode.getChild("jcr:content/metadata");
        if (jcrdataResource == null) {
            LOG.warn("Metadata resource not found for asset: {}", asset.getPath());
            return ValueMap.EMPTY;
        }
        
        return ResourceUtil.getValueMap(jcrdataResource);
    }
    public ResourceResolverFactory getResourceResolverFactory() {
        return resourceResolverFactory;
    }

    public void setResourceResolverFactory(ResourceResolverFactory resourceResolverFactory) {
        this.resourceResolverFactory = resourceResolverFactory;
    }

    public ResourceResolver getResourceResolver() {
        return resourceResolver;
    }

    public void setResourceResolver(ResourceResolver resourceResolver) {
        this.resourceResolver = resourceResolver;
    }

    public QueryBuilder getQueryBuilder() {
        return queryBuilder;
    }

    public void setQueryBuilder(QueryBuilder queryBuilder) {
        this.queryBuilder = queryBuilder;
    }

    public SearchResult getSearchResult() {
        return searchResult;
    }

    public void setSearchResult(SearchResult searchResult) {
        this.searchResult = searchResult;
    }

    public Resource getResource() {
        return resource;
    }

    public void setResource(Resource resource) {
        this.resource = resource;
    }
    private void createTechnicalDocumentsAssetFolder() {
        try {
            Session session = resourceResolver.adaptTo(Session.class);
            JcrUtil.createPath(PATH_TECHNICAL_DOCUMENTS, JcrResourceConstants.NT_SLING_ORDERED_FOLDER, session);
            session.save();
            LOG.info("created technical document asset folder at {}",PATH_TECHNICAL_DOCUMENTS);
        } catch (RepositoryException e) {
            LOG.error("Error creating SDS asset folder: {}", e.getMessage(), e);
        }
    }

}
