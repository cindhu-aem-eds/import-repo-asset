package com.ingredion.core.services.sharepoint.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ingredion.core.services.sharepoint.IngredionSharePointService;
import com.ingredion.core.services.taxonomy.models.*;
import com.ingredion.core.services.taxonomy.services.interceptors.LoggingRequestInterceptor;
import com.ingredion.core.services.taxonomy.services.interceptors.LoggingResponseInterceptor;
import com.ingredion.core.services.taxonomy.services.interceptors.SharepointHeaderInterceptor;
import org.apache.commons.lang3.StringUtils;
import org.apache.http.*;
import org.apache.http.client.config.RequestConfig;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.impl.client.HttpClients;
import org.apache.http.util.EntityUtils;
import org.apache.sling.api.resource.ResourceResolverFactory;
import org.osgi.service.component.annotations.*;
import org.osgi.service.metatype.annotations.Designate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

@Component(
        service = IngredionSharePointService.class,
        immediate = true
)
@Designate(ocd = SharePointConfig.class, factory = true)
public class DefaultIngredionSharePointService implements IngredionSharePointService {
    private static final Logger LOG = LoggerFactory.getLogger(DefaultIngredionSharePointService.class);
    @Reference
    private ResourceResolverFactory resourceResolverFactory;
    
    @Reference
    TokenService tokenService;

    private volatile SharePointConfig config;
    public static final String DEFAULT_SHAREPOINT_DOMAIN = "NA";
    public static final int DEFAULT_TIMEOUT = 180000;


    private static final int DEFAULT_SOCKET_TIMEOUT = 180000;

    private static final String spdomain = "ingredion";

    public static final int DEFAULT_SHAREPOINT_MAX_RESULTS = 10000;

    private String publicyes = "TaxCatchAll/Term ne null and Public eq 'Yes'";

    public static final String DEFAULT_SHAREPOINT_URL = "https://ingredion.sharepoint.com/sites/Product_quality/Thesource";

    public static final String DEFAULT_SHAREPOINT_USERNAME = "SA_SP_AEM@ingredion.onmicrosoft.com";

    public static final String DEFAULT_SHAREPOINT_PASSWORD = "U2AoxmCq85iq*Hp";

    public static final String DEFAULT_APPLICATIONS_TITLE = "Applications Master";

    public static final String DEFAULT_SUBAPPLICATIONS_TITLE = "SubApplicationsMaster";

    public static final String DEFAULT_ATTRIBUTES_TITLE = "Attributes";

    public static final String DEFAULT_PRODUCTS_TITLE = "Product Master";

    public static final String DEFAULT_DOCUMENT_TYPES_TITLE = "Product Master Document Types";

    public static final String DEFAULT_TECHNICAL_DOCUMENTS_TITLE = "Product";

    public static final String SELECT_FIELDS_DOCUMENT_TYPES = "ID,Title,Document_x0020_Type,Public,Extranet,DocTypeDisplayName,Modified";

    public static final String SELECT_FIELDS_PRODUCTS = "ID,Product_x0020_Name,ApplicationId,Attributes0Id,Extranet,Product,Public,Region,SubApplicationId,Modified,BrandName,ExternalURL,Description,ProductFamily,ProductType,Country,GrowthPlatform";

    public static final String SELECT_FIELDS_TECHNICAL_DOCUMENTS = "ID,LinkFilename,Product,DocumentType,Public,Extranet,EncodedAbsUrl,Modified,LanguageCode";

    public static final String CONNECT_TIMEOUT = "connect.timeout";

    public static final String SOCKET_TIMEOUT = "socket.timeout";
    
    
    private final Map<String, CacheEntry> cache = new ConcurrentHashMap<>();

    private static final long CACHE_EXPIRY_MILLIS = TimeUnit.HOURS.toMillis(20);
    
    final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    
    private Region region;
    private final Map<String, String> selectFields = new HashMap<>();
    private volatile String sharePointUrl;
    private volatile int sharePointMaxResults;
    private volatile String regionName, regionTitle;
    private volatile String applicationsTitle, subApplicationsTitle, attributesTitle, productsTitle, technicalDocumentsTitle, documentTypesTitle;
    @Override
    public Region getRegion() {
        region = new Region(regionName, regionName, regionTitle);
        LOG.info("regionName {}, regionName {}, regionTitle {}",regionName, regionName, regionTitle);
        return region;
    }
    
	@Override
	public List<Application> getApplications() {
		List<Map<String, Object>> items = getListFromCache(applicationsTitle);
		LOG.info("Applications list in updated class: {}", items.toString());
		return items.stream()
				.map(it -> new Application((Integer) it.get("ID"), (String) it.get("Title"), getModified(it)))
				.collect(Collectors.toList());
	}
    
    @SuppressWarnings("unchecked")
    @Override
    public List<SubApplication> getSubApplications() {
        try {
            List<Application> applications = getApplications();
            LOG.info("Applications from getApplications : {}", applications.size());
            List<Map<String, Object>> items = (List<Map<String, Object>>) getListFromCache(subApplicationsTitle);
              
            return items.stream()
                    .map(it -> {
						List<Integer> applicationIds = (List<Integer>) it.get("ApplicationId");
                        List<Application> applicationsForSubApplication = applications.stream()
                                .filter(app -> applicationIds.contains(app.getId()))
                                .collect(Collectors.toList());
                        return new SubApplication(
                                (Integer) it.get("ID"),
                                (String) it.get("Title"),
                                getModified(it),
                                applicationsForSubApplication);
                    })
                    .collect(Collectors.toList());
        }catch (ClassCastException e) {
            LOG.error("Failed to get items from cache for key '{}': {}", subApplicationsTitle, e.getMessage(), e);
            return Collections.emptyList();
        }
    }

    @SuppressWarnings("unchecked")
	@Override
    public List<Attribute> getAttributes() {
        try{
        List<SubApplication> subApplications = getSubApplications();
        LOG.info("Sub Applications from updated classes : {}", subApplications.size());
        List<Map<String, Object>> items = (List<Map<String, Object>>) getListFromCache(attributesTitle);

        return items.stream()
                .map(it -> {
                    List<Integer> subApplicationIds = (List<Integer>) it.get("SubApplicationsId");
                    List<SubApplication> subsForAttr = subApplications.stream()
                            .filter(sub -> subApplicationIds.contains(sub.getId()))
                            .collect(Collectors.toList());
                    return new Attribute(
                            (Integer) it.get("ID"),
                            (String) it.get("Title"),
                            getModified(it),
                            subsForAttr);
                })
                .collect(Collectors.toList());
        }catch (ClassCastException e) {
            LOG.error("Failed to get items from cache for key '{}': {}", subApplicationsTitle, e.getMessage(), e);
            return Collections.emptyList();
        }
    }

    @Override
    public List<Product> getProducts() {
        List<Application> applications = getApplications();
        List<SubApplication> subApplications = getSubApplications();
        List<Attribute> attributes = getAttributes();
        Map<Integer, Application> applicationsMap = buildListItemMap(applications);
        Map<Integer, SubApplication> subApplicationsMap = buildListItemMap(subApplications);
        Map<Integer, Attribute> attributesMap = buildListItemMap(attributes);

        List<Map<String, Object>> items = getListFromCache(productsTitle);
        LOG.info("Products from upgraded class : {} and products : {}", items.size(), items.toString());
        return items.stream()
                .map(it -> {
                    Integer id = getInteger(it, "ID");
                    List<Integer> appIds = getIntegerList(it, "ApplicationId");
                    List<Application> apps = appIds.stream().map(applicationsMap::get).collect(Collectors.toList());

                    List<Integer> subAppIds = getIntegerList(it, "SubApplicationId");
                    List<SubApplication> subs = subAppIds.stream().map(subApplicationsMap::get).collect(Collectors.toList());

                    List<Integer> attrIds = getIntegerList(it, "Attributes0Id");
                    List<Attribute> attrs = attrIds.stream().map(attributesMap::get).collect(Collectors.toList());

                    String name = ((String) it.get("Product_x0020_Name")).replaceFirst("[0-9]+;#", "");
                    if (name.contains("|")) name = StringUtils.substringBefore(name, "|");

                    String brand = Optional.ofNullable((String) it.get("BrandName")).orElse("Ingredion");
                    String externalUrl = Optional.ofNullable((String) it.get("ExternalURL")).orElse("Internal URL");
                    String description = Optional.ofNullable((String) it.get("Description")).orElse("");

                    String[] country = getStringArray(it, "Country");
                    String[] productFamily = getStringArray(it, "ProductFamily");
                    String[] productType = getStringArray(it, "ProductType");
                    String[] growthPlatform = getStringArray(it, "GrowthPlatform");

                    return new Product(id, name, getModified(it), getInteger((Map<String, Object>) it.get("Product"), "WssId"),
                            "Yes".equals(it.get("Public")), "Yes".equals(it.get("Extranet")),
                            apps, subs, attrs, brand, externalUrl, description, productFamily, productType, country, growthPlatform);
                })
                .collect(Collectors.toList());
    }

    @SuppressWarnings("unchecked")
    @Override
    public List<DocumentType> getDocumentTypes() {
        List<Map<String, Object>> items = getListFromCache(documentTypesTitle);
        LOG.info("Document Type List from upgraded class :{}", items.size());
        LOG.info("Got the response from sharepoint");
        List<DocumentType> documentTypes = new ArrayList<>();
        for (Map<String, Object> item : items) {
            Integer id = (Integer) item.get("ID");
            String title = (String) item.get("Title");
            Calendar modified = getModified(item);
            Integer wssId = null;            
			Map<String, Object> docType = (Map<String, Object>) item.get("Document_x0020_Type");
            if (docType != null) {
                wssId = getInteger(docType,"WssId");
            }

            String displayName = (String) item.get("DocTypeDisplayName");
            boolean isPublic = "Yes".equals(item.get("Public"));
            boolean isExtranet = "Yes".equals(item.get("Extranet"));

            DocumentType docTypeObj = new DocumentType(id, title, modified, wssId, displayName, isPublic, isExtranet);
            documentTypes.add(docTypeObj);
        }
       LOG.info("document types after upgrade: {}",documentTypes);
        return documentTypes;
    }

    @SuppressWarnings("unchecked")
	@Override
    public List<TechnicalDocument> getTechnicalDocuments() {
    	LOG.info("INSIDE GETTING TECHNICAL DOCUMENTS");
        List<DocumentType> dts = getDocumentTypes();
        Map<Integer, DocumentType> documentTypesMap = buildDocumentTypeItemMap(dts);
        List<Product> prods = getProducts();
        Map<Integer, Product> productsMap = buildProductsItemMap(prods);
        LOG.info("TECHNICAL DOCUMENT TITLE :{}",technicalDocumentsTitle);
        List<Map<String, Object>> items = getListFromCache(technicalDocumentsTitle);
        return items.stream()
                .map(it -> {
                    Integer id = getInteger(it, "ID");

                    Map<String, Object> dtMap = (Map<String, Object>) it.get("DocumentType");
                    Integer documentTypeId = dtMap != null ? getInteger(dtMap, "WssId") : null;
                    List<Map<String, Object>> prodList = (List<Map<String, Object>>) it.get("Product");
                    List<Integer> productIds = prodList != null ? prodList.stream().map(prod -> getInteger(prod, "WssId")).collect(Collectors.toList()) : Collections.emptyList();

                    DocumentType documentType = documentTypesMap.get(documentTypeId);
                    List<Product> productsForDoc = productIds.stream().map(productsMap::get).filter(Objects::nonNull).collect(Collectors.toList());

                    String url = "";
                   // String urlNew = "";
                    try {
                    	//url = it.get("EncodedAbsUrl") != null ? URLDecoder.decode((String) it.get("EncodedAbsUrl"), Charsets.UTF_8.name()) : "";
                    	//LOG.info("old URL using Charsets:{}", url);
                    	url = it.get("EncodedAbsUrl") != null ? URLDecoder.decode((String) it.get("EncodedAbsUrl"), StandardCharsets.UTF_8) : "";
                        LOG.info("New URL using StandardCharsets:{}", url);
                    } catch (Exception e) {
                        LOG.warn("Error decoding EncodedAbsUrl for technical document: {}", e.getMessage());
                    }

                    String languageCode = (String) it.get("LanguageCode");
                    String productNumber = "";
                    if (prodList != null && !prodList.isEmpty()) {
                        Object label = prodList.get(0).get("Label");
                        if (label != null) {
                            productNumber = StringUtils.substringAfter(label.toString(), " - ");
                            if (productNumber.contains("]"))
                                productNumber = productNumber.replace("]", " ").trim();
                        }
                    }
                    LOG.info("sharepoint title is  :{}",(String) it.get("LinkFilename"));
                    return new TechnicalDocument(id, (String) it.get("LinkFilename"), getModified(it),
                            documentType, "Yes".equals(it.get("Public")), "Yes".equals(it.get("Extranet")),
                            productsForDoc, url, languageCode, productNumber);
                })
                .collect(Collectors.toList());
    }

	@Override
	public InputStream getTechnicalDocument(String url) {
		LOG.info("Fetching technical document from SharePoint: {}", url);

		if (url == null || url.isEmpty()) {
			LOG.error("URL is null or empty — cannot fetch document");
			return null;
		}

		// Transform browser-style link into SharePoint REST API endpoint
		if (url.contains("/sites/") && !url.contains("/_api/")) {
			int index = url.indexOf("/sites/");
			String serverRelativeUrl = url.substring(index);
			LOG.info("my server relative path {}", serverRelativeUrl);
			
			// Proper encoding (spaces and slashes preserved)
			String encodedPath = String.format(
					"https://ingredion.sharepoint.com/sites/Product_quality/_api/web/getfilebyserverrelativeurl('%s')/$value", URLEncoder
							.encode(serverRelativeUrl, StandardCharsets.UTF_8).replace("%2F", "/").replace("+", "%20"));
			String encodedPath1=URLEncoder.encode(serverRelativeUrl,StandardCharsets.UTF_8);
			LOG.info("my new relative path {}", encodedPath1);
			
			String encodedPath2 = String.format(
					"https://ingredion.sharepoint.com/sites/Product_quality/_api/web/getfilebyserverrelativeurl('%s')/$value", URLEncoder
					.encode(serverRelativeUrl, StandardCharsets.UTF_8).replace("%2F", "/").replace("+", "%20"));
			
			LOG.info("my Converted API endpoint for document fetch: {}", encodedPath);
			LOG.info("my new Converted API endpoint for document fetch: {}", encodedPath2);
			
			String filePath = "/sites/Product_quality/SAquality/Product/TDS_ES_AMISOL_3408 #_10000000000000071_04.PDF";
			
			String siteUrl = "https://ingredion.sharepoint.com/sites/Product_quality";
			String endpoint = siteUrl +"/_api/web/GetFileByServerRelativePath(decodedurl='" +filePath.replace("'", "''") +"')/$value";
			
			LOG.info("using AI: {}", endpoint);
			try {
				HttpGet request = new HttpGet(endpoint);
				request.setHeader("Accept", "application/pdf");
				CloseableHttpClient httpClient = buildHttpClient(this.config);

				HttpResponse response = httpClient.execute(request);
				HttpEntity entity = response.getEntity();
				int status = response.getStatusLine().getStatusCode();
				LOG.info("Response status: {} | length: {} | URL: {}", status,
						entity != null ? entity.getContentLength() : -1, encodedPath);

				// Validate response
				if (entity == null || status != 200) {
					LOG.error("Entity is null or invalid HTTP {} from SharePoint while downloading: {}", status, url);
					EntityUtils.consumeQuietly(entity);
					return null;
				}

				// Convert response content into byte array
				byte[] bytes = EntityUtils.toByteArray(entity);
				if (bytes == null || bytes.length == 0) {
					LOG.error("Empty byte stream received from SharePoint for: {}", url);
					return null;
				}

				LOG.info("Successfully fetched {} bytes from SharePoint document", bytes.length);
				return new ByteArrayInputStream(bytes);
			} catch (Exception e) {
				LOG.info("Exception for sharepoint download doc-{}", url, e);
				return null;
			}
		} else {
			LOG.warn("Invalid or already encoded SharePoint URL: {}", url);
			return null;
		}
	}
    

    @Override
    public void invalidateCache() {
        cache.clear();
    }

    @Activate
    public synchronized void activate(SharePointConfig config) {
        this.config= config;
        initializeCache();

        modified(this.config);
        LOG.info("Activation Completed ");
        /*this.getApplications();
        this.getSubApplications();
        this.getAttributes();
        this.getDocumentTypes();
        this.getProducts();
        this.getTechnicalDocuments();*/
    }
    
	/*
	 * @Override public void initializeCache() { cache = CacheBuilder.newBuilder()
	 * .expireAfterWrite(20, HOURS) .build(new CacheLoader<String, Object>() {
	 * 
	 * @Override public Object load(String title) throws Exception { return
	 * getListItemsAsJson(title); } }); }
	 */
    
    @Override
    public void initializeCache() {
    	cache.clear();
    }
    
    @Override
    public void refreshCache() {
    	sharepointTitle().forEach(this::refreshCache);
    }

    @Override
    public Set<String> sharepointTitle(){
        Set<String> list = new HashSet<>();
        list.add(applicationsTitle);
        list.add(subApplicationsTitle);
        list.add(productsTitle);
        list.add(documentTypesTitle);
        list.add(technicalDocumentsTitle);
        return list;
    }
    
    
	@Override
	@SuppressWarnings("unchecked")
	public void refreshCache(String title) {
		List<Map<String, Object>> data = (List<Map<String, Object>>) getListItemsAsJson(title);
		if (data != null) {
			cache.put(title, new CacheEntry(data));
			LOG.info("cache refreshed successfully for title: {}", title);
		} else {
			LOG.info("No data returned while refreshing the cache for title: {}", title);
		}
	}
        

    private Object getListItemsAsJson(String title) {
        LOG.info("Inside LISTITEM AS JSON after Upgradation");
        try {
            // Build the query string safely
            StringBuilder urlBuilder = new StringBuilder();
            urlBuilder.append(sharePointUrl)
                    .append("/_api/Web/Lists/getbytitle('")
                    .append(URLEncoder.encode(title, StandardCharsets.UTF_8).replace("+", "%20"))
                    .append("')/Items");

            // Add top param
            urlBuilder.append("?$top=").append(sharePointMaxResults);

            // Select and filter fields if needed
            String select = selectFields.get(title);
            if (select != null && !select.isEmpty()) {
                String encodedSelect = URLEncoder.encode(select, StandardCharsets.UTF_8);
                urlBuilder.append("&$select=").append(URLEncoder.encode(select, StandardCharsets.UTF_8));
                if ("Product".equals(title) || "Product Master".equals(title)) {
                    urlBuilder.append("&$filter=").append(URLEncoder.encode(publicyes, StandardCharsets.UTF_8));
                }
            }

            String url = urlBuilder.toString();
            HttpGet request = new HttpGet(url);
            request.setHeader("Accept", "application/json");

            CloseableHttpClient httpClient = buildHttpClient(this.config);
            LOG.info("Inside Build Http Client in ItemListAsJSON");
            HttpResponse response = httpClient.execute(request);
            HttpEntity entity = response.getEntity();
            LOG.info("Built URL: {} {}", response.getStatusLine().getStatusCode(), url);
            if (entity == null || response.getStatusLine().getStatusCode() != 200) {
                LOG.error("Entity is null from HttpClient for SharePoint list: {}", title);
                Thread.sleep(3000);
                return getListItemsAsJson(title);
            }

            String responseAsString = EntityUtils.toString(entity);

            ObjectMapper objectMapper = new ObjectMapper();
            JsonNode root = objectMapper.readTree(responseAsString);
            LOG.info("Calling SharePoint list with title: {}", title);

            JsonNode valueNode = root.get("value");
            List<Map<String, Object>> resultList = new ArrayList<>();
            extractValueNodeAsProducts(valueNode, resultList);

            if(root.has("odata.nextLink")){
                fetchTechnicalDocuments(root.get("odata.nextLink").asText(),resultList);
            }
            LOG.info(" total product  {} ",resultList.size());
            return resultList;

        } catch (Exception e) {
            LOG.error("Exception in getListItemsAsJson for SharePoint: {}", title, e);
            return null;
        }
    }

    private void extractValueNodeAsProducts(JsonNode valueNode, List<Map<String, Object>> resultList) {
        if (valueNode != null && valueNode.isArray()) {
            for (JsonNode item : valueNode) {
                Map<String, Object> itemMap = OBJECT_MAPPER.convertValue(item, Map.class);
                resultList.add(itemMap);
            }
        }
    }
    private void fetchTechnicalDocuments(String url, List<Map<String, Object>> resultList) throws IOException, InterruptedException {
       LOG.info("Inside Fetching next set of technical documents - url is  {} ",url);
        HttpGet request = new HttpGet(url);
        request.setHeader("Accept", "application/json");

        CloseableHttpClient httpClient = buildHttpClient(this.config);
        LOG.info("Inside Build Http Client in fetchTechnicalDocuments");
        HttpResponse response = httpClient.execute(request);
        HttpEntity entity = response.getEntity();
        LOG.info("Built URL: {} {}", response.getStatusLine().getStatusCode(), url);
        if (entity == null || response.getStatusLine().getStatusCode() != 200) {
            LOG.error("Entity is null from HttpClient for SharePoint list: {}", url);
            Thread.sleep(3000);
            fetchTechnicalDocuments(url,resultList);
        }
        String responseAsString = EntityUtils.toString(entity);

        ObjectMapper objectMapper = new ObjectMapper();
        JsonNode root = objectMapper.readTree(responseAsString);
        LOG.info("Built URL -fetchTechnicalDocuments : {}", url);

        JsonNode valueNode = root.get("value");
        extractValueNodeAsProducts(valueNode, resultList);

        if(root.has("odata.nextLink")){
            fetchTechnicalDocuments(root.get("odata.nextLink").asText(), resultList);
        }
    }

    // Simple pretty printer for JSON response for the trace log
    private String prettyPrintJson(String json) {
        try {
            ObjectMapper mapper = new ObjectMapper();
            Object obj = mapper.readValue(json, Object.class);
            return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(obj);
        } catch (IOException e) {
            return json;
        }
    }

    @Modified
    public synchronized void modified(SharePointConfig configuration) {

        try {
            regionTitle = configuration.region_title();
            regionName = configuration.region_name();

            sharePointUrl = configuration.sharepoint_url();
            sharePointMaxResults = configuration.sharepoint_max_results();
            applicationsTitle = configuration.sharepoint_title_applications();
            subApplicationsTitle = configuration.sharepoint_title_subapplications();
            attributesTitle = configuration.sharepoint_title_attributes();
            productsTitle = configuration.sharepoint_title_products();
            technicalDocumentsTitle = configuration.sharepoint_title_technical_documents();
            documentTypesTitle = configuration.sharepoint_title_document_types();

            selectFields.put(documentTypesTitle, SELECT_FIELDS_DOCUMENT_TYPES);
            selectFields.put(productsTitle, SELECT_FIELDS_PRODUCTS);
            selectFields.put(technicalDocumentsTitle, SELECT_FIELDS_TECHNICAL_DOCUMENTS);
            getRegion();


            LOG.info("SharePoint service configuration updated. URL: {}, max results: {}", sharePointUrl, sharePointMaxResults);
        } catch (Exception e) {
            LOG.error("Error updating SharePoint service configuration: {}", e.getMessage(), e);
        }
    }

	@Deactivate
	public void deactivate() {
		if (cache != null) {
			cache.clear();
		}
		LOG.info("SharePoint service deactivated.");
	}

	@SuppressWarnings("unchecked")
    private List<Map<String, Object>> getListFromCache(String title) {
		LOG.info("Inside new upgraded cache method");
        try {
            CacheEntry entry = cache.get(title);
            if (entry == null || entry.isExpired()) {
            	synchronized (this) {
					entry = cache.get(title);
					if (entry == null || entry.isExpired()) {
						LOG.info("Cache cleared and getting data from SharePoint");
						List<Map<String, Object>> data = (List<Map<String, Object>>) getListItemsAsJson(title);
						entry = new CacheEntry(data);
						cache.put(title, entry);
					}
				}
            }
            
             return (List<Map<String, Object>>) entry.getValue();
            
        } catch (Exception e) {
            LOG.error("Error loading cache for {}: {}", title, e.getMessage(), e);
        }
        return Collections.emptyList();
    }

    private static Integer getInteger(Map<String, Object> map, String key) {

        Object value = map.get(key);
        if (value instanceof Integer) return (Integer) value;
        if (value instanceof Number) return ((Number) value).intValue();
        if (value != null) return Integer.valueOf(value.toString());
        return null;
    }

    private static List<Integer> getIntegerList(Map<String, Object> map, String key) {

        Object value = map.get(key);
        if (value instanceof List) {
            List<?> vlist = (List<?>) value;
            List<Integer> ints = new ArrayList<>();
            for (Object o : vlist) ints.add(getInteger(Collections.singletonMap("tmp", o), "tmp"));
            return ints;
        }
        if (value instanceof Integer) return Collections.singletonList((Integer) value);
        return Collections.emptyList();
    }

    private static String[] getStringArray(Map<String, Object> map, String key) {
        Object value = map.get(key);
        if (value instanceof List) {
            List<?> vlist = (List<?>) value;
            String[] arr = new String[vlist.size()];
            for (int i = 0; i < vlist.size(); i++) arr[i] = vlist.get(i) == null ? "" : vlist.get(i).toString();
            return arr;
        }
        if (value instanceof String[]) {
            return (String[]) value;
        }
        if (value instanceof String) {
            return new String[]{(String) value};
        }
        return new String[0];
    }
    private static Map<Integer, Product> buildProductsItemMap(List<Product> items) {
        return items.stream().collect(
        Collectors.toMap(
                Product::getTaxonomyId,
                item -> item,
                (existing, replacement) -> {
                    LOG.warn("Duplicate taxonomyId found in products: {}", existing.getTaxonomyId());
                    return existing;
                }
        ));
    }

    private static <T extends ListItem> Map<Integer, T> buildListItemMap(List<T> items) {

        return items.stream().collect(Collectors.toMap(ListItem::getId, item -> item));
    }

    private static Map<Integer, DocumentType> buildDocumentTypeItemMap(List<DocumentType> items) {
        return items.stream().collect(
                Collectors.toMap(
                        DocumentType::getTaxonomyId,
                        item -> item,
                        (existing, replacement) -> {
                            LOG.warn("Duplicate taxonomyId found: {}", existing.getTaxonomyId());
                            return existing;
                        }
                )
        );
    }

    
	/*
	 * Never used anywhere
	 * 	 
	 * private static Map<Integer, Product> buildProductItemMap(List<Product> items)
	 * {
	 * 
	 * // handle duplicates by keeping the first entry, logging a warning return
	 * items.stream().collect(Collectors.toMap( Product::getTaxonomyId, item ->
	 * item, (existing, replacement) -> { LOG.warn("Duplicate taxonomyId found: {}",
	 * existing.getTaxonomyId()); return existing; } )); }
	 */

    private static Calendar getModified(Map<String, Object> item) {
        try {
            String dateStr = (String) item.get("Modified");
            java.util.Date date = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss").parse(dateStr);
            Calendar cal = Calendar.getInstance();
            cal.setTime(date);
            return cal;
        } catch (Exception e) {
            throw new RuntimeException("Parse error in getModified", e);
        }
    }

    // Changed from private to protected to allow mocking in tests
    protected CloseableHttpClient buildHttpClient(SharePointConfig configuration) {
    	LOG.info("Inside Build Http Client Method");
        int connectTimeout = configuration.connectTimeout();
        int socketTimeout = configuration.socketTimeout();

        RequestConfig requestConfig = RequestConfig.custom()
                .setConnectTimeout(connectTimeout)
                .setSocketTimeout(socketTimeout)
                .build();
        
        
        // Interceptors
        HttpRequestInterceptor sharepointHeaderInterceptor = new SharepointHeaderInterceptor(tokenService);
        HttpRequestInterceptor loggingRequestInterceptor = new LoggingRequestInterceptor();
        HttpResponseInterceptor loggingResponseInterceptor = new LoggingResponseInterceptor();

        return HttpClients.custom()
                .setDefaultRequestConfig(requestConfig)
                .addInterceptorFirst(loggingRequestInterceptor)
                .addInterceptorFirst(sharepointHeaderInterceptor)
                .addInterceptorLast(loggingResponseInterceptor)
                .build();
    }
    
    
	private static class CacheEntry {
		private final List<Map<String, Object>> value;
		private final long timestamp;

		CacheEntry(List<Map<String, Object>> value) {
			this.value = value;
			this.timestamp = System.currentTimeMillis();
		}

		boolean isExpired() {
			return System.currentTimeMillis() - timestamp > CACHE_EXPIRY_MILLIS;
		}

		Object getValue() {
			return value;
		}
	}
}
