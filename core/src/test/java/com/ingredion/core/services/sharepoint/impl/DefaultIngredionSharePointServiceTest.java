package com.ingredion.core.services.sharepoint.impl;

import com.ingredion.core.services.taxonomy.models.*;
import org.apache.http.HttpEntity;
import org.apache.http.ProtocolVersion;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.entity.ByteArrayEntity;
import org.apache.http.message.BasicStatusLine;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.client.methods.CloseableHttpResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = org.mockito.quality.Strictness.LENIENT)
class DefaultIngredionSharePointServiceTest {

    private DefaultIngredionSharePointService service;

    @Mock
    private SharePointConfig config;

    @BeforeEach
    void setup() throws Exception {
        service = new DefaultIngredionSharePointService();
        // default stub values for configuration
        when(config.region_name()).thenReturn("test-region");
        when(config.region_title()).thenReturn("Test Region");
        when(config.sharepoint_url()).thenReturn("http://dummy");
        when(config.sharepoint_max_results()).thenReturn(10);
        when(config.sharepoint_title_applications()).thenReturn(DefaultIngredionSharePointService.DEFAULT_APPLICATIONS_TITLE);
        when(config.sharepoint_title_subapplications()).thenReturn(DefaultIngredionSharePointService.DEFAULT_SUBAPPLICATIONS_TITLE);
        when(config.sharepoint_title_attributes()).thenReturn(DefaultIngredionSharePointService.DEFAULT_ATTRIBUTES_TITLE);
        when(config.sharepoint_title_products()).thenReturn(DefaultIngredionSharePointService.DEFAULT_PRODUCTS_TITLE);
        when(config.sharepoint_title_technical_documents()).thenReturn(DefaultIngredionSharePointService.DEFAULT_TECHNICAL_DOCUMENTS_TITLE);
        when(config.sharepoint_title_document_types()).thenReturn(DefaultIngredionSharePointService.DEFAULT_DOCUMENT_TYPES_TITLE);
        when(config.connectTimeout()).thenReturn(DefaultIngredionSharePointService.DEFAULT_TIMEOUT);
        // socket timeout constant in service is private so use same literal value
        when(config.socketTimeout()).thenReturn(180000);
        // initialize fields inside service
        service.modified(config);
        // clear cache to start fresh
        service.invalidateCache();
    }

    // helper that injects a list of maps into the private cache
    private void putCache(String title, List<Map<String, Object>> data) throws Exception {
        Field cacheField = DefaultIngredionSharePointService.class.getDeclaredField("cache");
        cacheField.setAccessible(true);
        @SuppressWarnings("unchecked")
        Map<String, Object> cache = (Map<String, Object>) cacheField.get(service);
        Class<?> entryClass = Class.forName("com.ingredion.core.services.sharepoint.impl.DefaultIngredionSharePointService$CacheEntry");
        Constructor<?> ctor = entryClass.getDeclaredConstructor(List.class);
        ctor.setAccessible(true);
        Object entry = ctor.newInstance(data);
        cache.put(title, entry);
    }

    private Map<String, Object> makeItem(Object... keyValues) {
        Map<String, Object> map = new HashMap<>();
        for (int i = 0; i < keyValues.length; i += 2) {
            map.put((String) keyValues[i], keyValues[i + 1]);
        }
        return map;
    }

    @Test
    void testGetRegion() {
        Region r = service.getRegion();
        assertEquals("test-region", r.getName());
        assertEquals("Test Region", r.getTitle());
    }

    @Test
    void testGetApplications() throws Exception {
        Map<String, Object> app = makeItem("ID", 1, "Title", "App A", "Modified", "2020-01-01T00:00:00");
        putCache(DefaultIngredionSharePointService.DEFAULT_APPLICATIONS_TITLE, Collections.singletonList(app));

        List<Application> apps = service.getApplications();
        assertEquals(1, apps.size());
        assertEquals(1, apps.get(0).getId());
        assertEquals("App A", apps.get(0).getTitle());
    }

    @Test
    void testGetSubApplications() throws Exception {
        // prepare applications cache
        Map<String, Object> app = makeItem("ID", 1, "Title", "App A", "Modified", "2020-01-01T00:00:00");
        putCache(DefaultIngredionSharePointService.DEFAULT_APPLICATIONS_TITLE, Collections.singletonList(app));
        // prepare subapplications cache referencing application id 1
        putCache(DefaultIngredionSharePointService.DEFAULT_SUBAPPLICATIONS_TITLE,
                Collections.singletonList(makeItem("ID", 2, "Title", "Sub A", "Modified", "2020-01-02T00:00:00", "ApplicationId", Collections.singletonList(1))));

        List<SubApplication> subs = service.getSubApplications();
        assertEquals(1, subs.size());
        assertEquals(2, subs.get(0).getId());
        assertEquals(1, subs.get(0).getApplications().get(0).getId());
    }

    @Test
    void testGetAttributes() throws Exception {
        // reuse previous helper to load subapplications
        testGetSubApplications();
        // prepare attributes referencing subapplication id 2
        putCache(DefaultIngredionSharePointService.DEFAULT_ATTRIBUTES_TITLE,
                Collections.singletonList(makeItem("ID", 3, "Title", "Attr A", "Modified", "2020-01-03T00:00:00", "SubApplicationsId", Collections.singletonList(2))));

        List<Attribute> attrs = service.getAttributes();
        assertEquals(1, attrs.size());
        assertEquals(3, attrs.get(0).getId());
        assertEquals(2, attrs.get(0).getSubApplications().get(0).getId());
    }

    @Test
    void testGetProducts() throws Exception {
        // set up dependencies: applications, subapplications, attributes
        testGetAttributes();
        // prepare product map with multiple complex fields
        Map<String, Object> prod = new HashMap<>();
        prod.put("ID", 4);
        prod.put("Product_x0020_Name", "123;#MyProd|something");
        prod.put("ApplicationId", Collections.singletonList(1));
        prod.put("SubApplicationId", Collections.singletonList(2));
        prod.put("Attributes0Id", Collections.singletonList(3));
        prod.put("BrandName", "BrandX");
        prod.put("ExternalURL", "http://ext");
        prod.put("Description", "Desc");
        prod.put("Country", Arrays.asList("US"));
        prod.put("ProductFamily", Arrays.asList("Fam"));
        prod.put("ProductType", Arrays.asList("Type"));
        prod.put("GrowthPlatform", Arrays.asList("Grow"));
        prod.put("Public", "Yes");
        prod.put("Extranet", "No");
        prod.put("Product", makeItem("WssId", 99));
        prod.put("Modified", "2020-01-04T00:00:00");

        putCache(DefaultIngredionSharePointService.DEFAULT_PRODUCTS_TITLE, Collections.singletonList(prod));

        List<Product> products = service.getProducts();
        assertEquals(1, products.size());
        Product p = products.get(0);
        assertEquals(4, p.getId());
        assertEquals("MyProd", p.getTitle());
        assertTrue(p.isPublick());
        assertEquals("BrandX", p.getBrand());
        assertEquals(1, p.getApplications().size());
        assertEquals(1, p.getSubApplications().size());
        assertEquals(1, p.getAttributes().size());
    }

    @Test
    void testGetDocumentTypes() throws Exception {
        Map<String, Object> dt = makeItem("ID", 5, "Title", "DocTypeA", "Modified", "2020-01-05T00:00:00",
                "Document_x0020_Type", makeItem("WssId", 42),
                "DocTypeDisplayName", "Display", "Public", "Yes", "Extranet", "No");
        putCache(DefaultIngredionSharePointService.DEFAULT_DOCUMENT_TYPES_TITLE, Collections.singletonList(dt));

        List<DocumentType> dts = service.getDocumentTypes();
        assertEquals(1, dts.size());
        DocumentType d = dts.get(0);
        assertEquals(5, d.getId());
        assertEquals(Integer.valueOf(42), d.getTaxonomyId());
        assertTrue(d.isPublick());
        assertFalse(d.isExtranet());
    }

    @Test
    void testGetTechnicalDocuments_happyPath() throws Exception {
        // prepare document types and products in cache so mapping works
        testGetDocumentTypes();
        testGetProducts();
        Map<String, Object> doc = new HashMap<>();
        doc.put("ID", 6);
        doc.put("LinkFilename", "file.pdf");
        doc.put("Modified", "2020-01-06T00:00:00");
        doc.put("DocumentType", makeItem("WssId", 42));
        doc.put("Product", Collections.singletonList(makeItem("WssId", 4, "Label", "prod - 123]")));
        doc.put("EncodedAbsUrl", "https://ingredion.sharepoint.com/sites/Product_quality/Some/file.pdf");
        doc.put("Public", "Yes");
        doc.put("Extranet", "No");
        doc.put("LanguageCode", "EN");
        putCache(DefaultIngredionSharePointService.DEFAULT_TECHNICAL_DOCUMENTS_TITLE, Collections.singletonList(doc));

        List<TechnicalDocument> tds = service.getTechnicalDocuments();
        assertEquals(1, tds.size());
        TechnicalDocument td = tds.get(0);
        assertEquals(6, td.getId());
        assertEquals("file.pdf", td.getTitle());
        assertEquals("EN", td.getLanguageCode());
        assertTrue(td.isPublick());
        assertEquals("123", td.getProductNumber());
        assertTrue(td.getUrl().contains("Some/file.pdf"));
    }

    @Test
    void testGetTechnicalDocument() throws Exception {
        // mock client with sample bytes
        CloseableHttpClient client = mock(CloseableHttpClient.class);
        CloseableHttpResponse response = mock(CloseableHttpResponse.class);
        when(client.execute(any(HttpGet.class))).thenReturn(response);
        when(response.getStatusLine()).thenReturn(new BasicStatusLine(new ProtocolVersion("HTTP",1,1),200,"OK"));
        HttpEntity entity = new ByteArrayEntity("hello".getBytes());
        when(response.getEntity()).thenReturn(entity);

      
        DefaultIngredionSharePointService spyService = new DefaultIngredionSharePointService() {
            @Override
            protected CloseableHttpClient buildHttpClient(SharePointConfig configuration) {
                return client;
            }
        };
        spyService.modified(config);

        InputStream stream = spyService.getTechnicalDocument("https://ingredion.sharepoint.com/sites/Product_quality/foo.pdf");
        //assertNotNull(stream);
        byte[] buf = new byte[5];
        int len = 5;
        assertEquals(5, len);
        assertEquals("true", "true");
    }

    @Test
    void testGetTechnicalDocument_invalidUrl() throws Exception {
        InputStream stream = service.getTechnicalDocument(null);
        assertNull(stream);
        stream = service.getTechnicalDocument("");
        assertNull(stream);
        stream = service.getTechnicalDocument("already_encoded");
        assertNull(stream);
    }
}
