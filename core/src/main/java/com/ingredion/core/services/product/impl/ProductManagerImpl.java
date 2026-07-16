package com.ingredion.core.services.product.impl;


import com.adobe.cq.dam.cfm.ContentFragment;
import com.day.cq.search.PredicateGroup;
import com.day.cq.search.Query;
import com.day.cq.search.QueryBuilder;
import com.day.cq.search.result.Hit;
import com.day.cq.search.result.SearchResult;
import com.ingredion.core.services.constants.IngredionImporterConstants;
import com.ingredion.core.services.product.ProductManager;
import com.ingredion.core.services.sharepoint.IngredionSharePointService;
import com.ingredion.core.services.taxonomy.models.*;
import org.apache.sling.api.SlingHttpServletRequest;
import org.apache.sling.api.resource.Resource;
import org.apache.sling.api.resource.ResourceResolver;
import org.apache.sling.api.resource.ResourceResolverFactory;
import org.apache.sling.api.resource.ValueMap;
import org.osgi.service.component.annotations.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.jcr.RepositoryException;
import javax.jcr.Session;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;

/**
 * Default implementation of the ProductPageManager interface.
 */
@Component(
        service = ProductManager.class
)

public class ProductManagerImpl implements ProductManager {
    @Reference(cardinality = ReferenceCardinality.MULTIPLE, policy = ReferencePolicy.DYNAMIC)
    private final List<IngredionSharePointService> sharePointServices = new CopyOnWriteArrayList<>();

    private static final Logger LOG = LoggerFactory.getLogger(ProductManagerImpl.class);

    @Reference
    private ResourceResolverFactory resourceResolverFactory;

    private ResourceResolver resourceResolver;

    @Override
    public List<ProductContentFragment> getProductPages(Region region) {
        resourceResolver.refresh();
        List<Application> applications = this.getApplications(region);
        List<SubApplication> subApplications = this.getSubApplications(region);
        List<Attribute> attributes = this.getAttributes(region);

        String cfFolderPath = "/content/dam/content-fragments/products/" + region.getName();
        Resource cfFolder = resourceResolver.getResource(cfFolderPath);
        List<ProductContentFragment> productContentFragments = new ArrayList<>();
        Resource cfRoot = resourceResolver.getResource(cfFolderPath);
        if (cfRoot != null) {
            if (cfFolder != null) {
                for (Resource cfResource : cfFolder.getChildren()) {
                    Resource jcrContent = cfResource.getChild("jcr:content");
                    if (jcrContent != null && Boolean.TRUE.equals(jcrContent.getValueMap().get("contentFragment", Boolean.class))) {
                        Resource dataResource = jcrContent.getChild("data");
                        if (dataResource != null) {
                            Product product = buildProductFromContentFragment(dataResource, applications, subApplications, attributes);
                            productContentFragments.add(new ProductContentFragment(dataResource.adaptTo(ContentFragment.class), product,cfResource));
                        }
                    }
                }
            }

        }
        return productContentFragments;

    }

    @Override
    public List<Product> getProducts(Region region) {
        LOG.info("Inside getProducts- region:{}",region );
        resourceResolver.refresh();
        List<Application> applications = this.getApplications(region);
        List<SubApplication> subApplications = this.getSubApplications(region);
        List<Attribute> attributes = this.getAttributes(region);

        String cfFolderPath = "/content/dam/content-fragments/products/" + region.getName();
        Resource cfFolder = resourceResolver.getResource(cfFolderPath);
        LOG.info("cfFolder : {}" ,cfFolder );
        List<Product> products = new ArrayList<>();
        Resource cfRoot = resourceResolver.getResource(cfFolderPath);
        LOG.info("cfRoot : {}" ,cfRoot );
        if (cfRoot != null) {
            if (cfFolder != null) {
                for (Resource cfResource : cfFolder.getChildren()) {
                    Resource jcrContent = cfResource.getChild("jcr:content");
                    LOG.info("jcrContent : {}" ,jcrContent );
                    if (jcrContent != null && Boolean.TRUE.equals(jcrContent.getValueMap().get("contentFragment", Boolean.class))) {
                        Resource dataResource = jcrContent.getChild("data");
                        LOG.info("dataResource : {}" ,dataResource );
                        if (dataResource != null) {
                            Product product = buildProductFromContentFragment(dataResource, applications, subApplications, attributes);
                            LOG.info("product from getProducts :{}" , product);
                            products.add(product);
                        }
                    }
                }
            }

        }
        return products;

    }
    @Override
    public List<Application> getApplications(Region region) {
        List<Application> applications = new ArrayList<>();
        String cfFolderPath = "/content/dam/content-fragments/applications/" + region.getName();
        Resource cfFolder = resourceResolver.getResource(cfFolderPath);
        List<ProductContentFragment> productContentFragments = new ArrayList<>();
        Resource cfRoot = resourceResolver.getResource(cfFolderPath);
        if (cfRoot != null) {
            if (cfFolder != null) {
                for (Resource cfResource : cfFolder.getChildren()) {
                    Resource jcrContent = cfResource.getChild("jcr:content");
                    if (jcrContent != null && Boolean.TRUE.equals(jcrContent.getValueMap().get("contentFragment", Boolean.class))) {

                        Resource master = jcrContent.getChild("data/master");
                        if (master == null) return null;
                        ValueMap properties = master.getValueMap();

                        Integer id = properties.get("id", Integer.class);
                        Calendar lastModified = properties.get("modified", Calendar.class);
                        String title = properties.get("title", String.class);

                        applications.add(new Application(id, title, lastModified));
                    }
                }
            }

        }
        return applications;

    }
    @Override
    public List<SubApplication> getSubApplications(Region region) {
        List<SubApplication> subApplications = new ArrayList<>();
        String cfFolderPath = "/content/dam/content-fragments/sub-applications/" + region.getName();
        Resource cfFolder = resourceResolver.getResource(cfFolderPath);
        List<ProductContentFragment> productContentFragments = new ArrayList<>();
        Resource cfRoot = resourceResolver.getResource(cfFolderPath);
        List<Application> applications = this.getApplications(region);
        if (cfRoot != null) {
            if (cfFolder != null) {
                for (Resource cfResource : cfFolder.getChildren()) {
                    Resource jcrContent = cfResource.getChild("jcr:content");
                    if (jcrContent != null && Boolean.TRUE.equals(jcrContent.getValueMap().get("contentFragment", Boolean.class))) {
                        Resource master = jcrContent.getChild("data/master");
                        if (master == null) return null;
                        ValueMap properties = master.getValueMap();

                        Integer id = properties.get("id", Integer.class);
                        Calendar lastModified = properties.get("modified", Calendar.class);
                        String title = properties.get("title", String.class);
                        String[] appid = properties.get("applicationIds", String[].class);
                        List<Integer> subApplicationsIds = (appid != null)
                                ? Arrays.stream(appid)
                                .map(Integer::parseInt)
                                .collect(Collectors.toList())
                                : Collections.emptyList();
                        List<Application> applicationList = applications.stream().filter(a -> subApplicationsIds.contains(a.getId())).collect(Collectors.toList());
                        subApplications.add(new SubApplication(id, title, lastModified, applicationList));
                    }
                }
            }

        }
        return subApplications;

    }
    @Override
    public List<Attribute> getAttributes(Region region) {
        List<Attribute> attributes = new ArrayList<>();
        String cfFolderPath = "/content/dam/content-fragments/attributes/" + region.getName();
        Resource cfFolder = resourceResolver.getResource(cfFolderPath);
        List<SubApplication> subApplications = this.getSubApplications(region);
        Resource cfRoot = resourceResolver.getResource(cfFolderPath);
        if (cfRoot != null) {
            if (cfFolder != null) {
                for (Resource cfResource : cfFolder.getChildren()) {
                    Resource jcrContent = cfResource.getChild("jcr:content");
                    if (jcrContent != null && Boolean.TRUE.equals(jcrContent.getValueMap().get("contentFragment", Boolean.class))) {
                        Resource master = jcrContent.getChild("data/master");
                        if (master == null) return null;
                        ValueMap properties = master.getValueMap();

                        Integer id = properties.get("id", Integer.class);
                        Calendar lastModified = properties.get("modified", Calendar.class);
                        String title = properties.get("title", String.class);
                        String[] subApplicationsId = properties.get("subApplicationsId", String[].class);
                        List<Integer> subApplicationsIds = (subApplicationsId != null) ?
                                Arrays.stream(subApplicationsId)
                                        .map(Integer::parseInt)
                                        .collect(Collectors.toList())
                                : Collections.emptyList();

                        List<SubApplication> subApplicationList = subApplications.stream().filter(a -> subApplicationsIds.contains(a.getId())).collect(Collectors.toList());
                        attributes.add(new Attribute(id, title,lastModified, subApplicationList));

                    }
                }
            }

        }
        return attributes;

    }
    @Override
    public List<DocumentType> getDocumentTypes(Region region) {
        LOG.info("Entered into getDocumentTypes");
        List<DocumentType> documentTypes = new ArrayList<>();
        String cfFolderPath = "/content/dam/content-fragments/document-type/" + region.getName();
        Resource cfFolder = resourceResolver.getResource(cfFolderPath);
        LOG.info("cfFolder:{}" , cfFolder);
        Resource cfRoot = resourceResolver.getResource(cfFolderPath);
        LOG.info("cfRoot:{}" , cfRoot);

        if (cfRoot != null) {
            if (cfFolder != null) {
                for (Resource cfResource : cfFolder.getChildren()) {
                    Resource jcrContent = cfResource.getChild("jcr:content");
                    if (jcrContent != null && Boolean.TRUE.equals(jcrContent.getValueMap().get("contentFragment", Boolean.class))) {

                        Resource master = jcrContent.getChild("data/master");
                        if (master == null) return null;
                        ValueMap properties = master.getValueMap();

                        Integer id = properties.get("id", Integer.class);
                        Integer taxonomyId = properties.get("taxonomyId", Integer.class);
                        Calendar lastModified = properties.get("modified", Calendar.class);
                        String title = properties.get("title", String.class);
                        LOG.info("title of documenttype:{}",title);
                        String displayName = properties.get("displayName", String.class);
                        LOG.info("displayName of documenttype:{}",displayName);
                        Boolean extranet = properties.get("extranet", Boolean.class);
                        Boolean publick = properties.get("public", Boolean.class);

                        documentTypes.add(new DocumentType(id,title,lastModified,taxonomyId,displayName,publick,extranet));

                        LOG.info("list of DocumentType: {}", documentTypes);
                    }
                }
            }

        }

        return documentTypes;

    }

    @Override
    public DocumentType getDocumentType(Region region, String docType) {
        return getDocumentTypes(region).stream().filter(doc -> doc.getDisplayName().equals(docType)).findFirst().get();
    }

    @Override
    public ProductSummary getProduct(String region, String id, QueryBuilder queryBuilder, final SlingHttpServletRequest req) {
        List<ProductSummary> products = getProducts(region, id, queryBuilder, req);
        return (id != null && !id.trim().isEmpty() && !products.isEmpty()) ? products.get(0) : null;
    }
    @Override
    public List<ProductSummary> getProducts(String region, String id, QueryBuilder queryBuilder, final SlingHttpServletRequest req) {
        String productsCfPath = IngredionImporterConstants.CONTENT_FRAGMENTS_PRODUCTS + region;
        Map<String, String> predicates = new HashMap<>();
        predicates.put("path", productsCfPath);
        predicates.put("type", "dam:Asset");
        predicates.put("contentfragment", "true");
        predicates.put("property", "jcr:content/data/cq:model");
        predicates.put("property.value", "/conf/ingredion/pdp/settings/dam/cfm/models/products");
        if (id != null && !id.trim().isEmpty()) {
            predicates.put("property", "jcr:content/data/master/id");
            predicates.put("property.value", id);
            predicates.put("p.limit", "1");
        } else {
            predicates.put("p.limit", "-1");
        }
        LOG.info("Query generated for getProduct() --- {}", predicates);

        Session session = req.getResourceResolver().adaptTo(Session.class);
        Query query = queryBuilder.createQuery(PredicateGroup.create(predicates), session);
        SearchResult result = query.getResult();
        List<ProductSummary> products = new ArrayList<>();

        for (Hit hit : result.getHits()) {
            try {
                Resource cfResource = hit.getResource();
                ProductSummary summary = mapResourceToProductSummary(cfResource);
                if (summary != null) {
                    products.add(summary);
                }
            } catch (RepositoryException e) {
                throw new RuntimeException(e);
            }
        }
        return products;
    }

    private ProductSummary mapResourceToProductSummary(Resource cfResource) {
        if (cfResource == null) return null;
        String cfPath = cfResource.getPath();
        String cfName = cfResource.getName();

        Resource master = cfResource.getChild("jcr:content/data/master");
        if (master == null) return null;
        ValueMap props = master.getValueMap();

        Integer id = props.get("id", Integer.class);
        String name = props.get("productName", String.class);

        return new ProductSummary(id, name, cfName, cfPath);
    }

    @Override
    public List<String> getCfIds(Region region, String rootpath) {
        String cfFolderPath = rootpath +"/"+ region.getName();
        Resource cfFolder = resourceResolver.getResource(cfFolderPath);
        List<String> cfIds = new ArrayList<>();
        if (cfFolder != null) {
            for (Resource cfResource : cfFolder.getChildren()) {
                cfIds.add(cfResource.getPath());
            }
        }
        return cfIds;
    }

    @Override
    public void commit() {
        LOG.info("committing...");
        try {
            resourceResolver.commit();
        } catch (Exception e) {
            LOG.error("Error committing changes", e);
        }
    }

    @Override
    public void revert() {
        resourceResolver.revert();
    }

    @Activate
    protected void activate() {
        try {
            Map<String, Object> param = new HashMap<>();
            param.put(ResourceResolverFactory.SUBSERVICE, "productPageManager");
            resourceResolver = resourceResolverFactory.getServiceResourceResolver(param);
        } catch (Exception e) {
            LOG.error("Error activating DefaultProductPageManager", e);
        }
    }

    @Deactivate
    protected void deactivate() {
        if (resourceResolver != null && resourceResolver.isLive()) {
            resourceResolver.close();
        }
    }

    private Product buildProductFromContentFragment(Resource cfDataResource, List<Application> applications,
                                                    List<SubApplication> subApplications, List<Attribute> attributes) {
        LOG.info("inside buildProduct");
        LOG.info("cfDataResource:{}", cfDataResource);
        if (cfDataResource == null) return null;

        Resource master = cfDataResource.getChild("master");
        if (master == null) return null;
        LOG.info("master:{}", master);
        ValueMap properties = master.getValueMap();

        Integer id = properties.get("id", Integer.class);
        Calendar lastModified = properties.get("modified", Calendar.class);
        boolean isPublic = properties.get("public", false);
        boolean isExtranet = properties.get("extranet", false);

        List<Application> applicationsForProduct = findListItems(properties, applications, "applicationIds");
        List<SubApplication> subApplicationsForProduct = findListItems(properties, subApplications, "subApplicationIds");
        List<Attribute> attributesForProduct = findListItems(properties, attributes, "attributeIds");

        String brand = properties.get("brand", String.class);
        String productName = properties.get("productName", String.class);
        LOG.info("Inside buildProduct productName:{}",productName);
        Integer taxonomyId = properties.get("taxonomyId", Integer.class);
        String externalUrl = properties.get("externalUrl", String.class);
        String description = properties.get("description", String.class);
        String[] productFamily = properties.get("productFamily", String[].class);
        String[] productType = properties.get("productType", String[].class);
        String[] country = properties.get("country", String[].class);
        String[] growthPlatform = properties.get("growthPlatform", String[].class);

        return new Product(id, productName, lastModified, taxonomyId, isPublic, isExtranet,
                applicationsForProduct, subApplicationsForProduct, attributesForProduct, brand, externalUrl,
                description, productFamily, productType, country, growthPlatform);

    }

    private <T extends ListItem> List<T> findListItems(ValueMap properties, List<T> items, String propertyName) {
        // Get the property values as String array
        String[] ids = properties.get(propertyName, String[].class);

        if (ids == null) {
            return new ArrayList<>();
        }

        // Filter items that match the IDs
        List<String> idList = List.of(ids);
        return items.stream()
                .filter(item -> idList.contains(item.getId().toString()))
                .collect(Collectors.toList());
    }
}

