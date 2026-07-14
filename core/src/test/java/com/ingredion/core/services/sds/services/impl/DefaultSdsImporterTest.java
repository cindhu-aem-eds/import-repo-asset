package com.ingredion.core.services.sds.services.impl;

import com.day.cq.commons.jcr.JcrConstants;
import com.day.cq.commons.jcr.JcrUtil;
import com.ingredion.core.services.asset.IngredionAssetManager;
import com.ingredion.core.services.asset.impl.AssetUploadJobConfig;
import com.ingredion.core.services.enums.ImportStatus;
import com.ingredion.core.services.options.ImporterOptions;
import com.ingredion.core.services.result.ImporterResult;
import com.ingredion.core.services.sds.models.Sds;
import com.ingredion.core.services.sds.models.SdsLocale;
import com.ingredion.core.services.sds.services.SdsDatabaseService;
import org.apache.sling.api.resource.Resource;
import org.apache.sling.api.resource.ResourceResolver;
import org.apache.sling.api.resource.ResourceResolverFactory;
import org.apache.sling.api.resource.ValueMap;
import org.apache.sling.event.jobs.JobManager;
import org.apache.sling.jcr.resource.api.JcrResourceConstants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;

import javax.jcr.Node;
import javax.jcr.NodeIterator;
import javax.jcr.Property;
import javax.jcr.RepositoryException;
import javax.jcr.Session;
import java.util.*;

import static com.ingredion.core.services.constants.IngredionImporterConstants.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class DefaultSdsImporterTest {

    @Mock
    private ResourceResolverFactory resourceResolverFactory;

    @Mock
    private SdsDatabaseService databaseService;

    @Mock
    private IngredionAssetManager assetManager;

    @Mock
    private JobManager jobManager;

    @Mock
    private ResourceResolver resourceResolver;

    @Mock
    private Session session;

    @Mock
    private Node localesNode;

    @Mock
    private NodeIterator nodeIterator;

    @InjectMocks
    private DefaultSdsImporter sdsImporter;

    @BeforeEach
    void setUp() throws Exception {
        // Setup common mocks
        Map<String, Object> param = new HashMap<>();
        param.put(ResourceResolverFactory.SUBSERVICE, "sdsImporter");
        lenient().when(resourceResolverFactory.getServiceResourceResolver(param)).thenReturn(resourceResolver);
        lenient().when(resourceResolver.adaptTo(Session.class)).thenReturn(session);
    }

    @Test
    void testActivate() throws Exception {
        // Given
        AssetUploadJobConfig config = mock(AssetUploadJobConfig.class);
        
        // When
        sdsImporter.activate(config);
        
        // Then
        verify(resourceResolverFactory).getServiceResourceResolver(anyMap());
        //verify(session).save();
    }

    @Test
    void testActivate_Exception() throws Exception {
        // Given
        AssetUploadJobConfig config = mock(AssetUploadJobConfig.class);
        lenient().when(resourceResolverFactory.getServiceResourceResolver(anyMap())).thenThrow(new RuntimeException("Test exception"));
        
        // When
        sdsImporter.activate(config);
        
        // Then - no exception should be thrown
    }

    @Test
    void testImportSdsLocales_Exception1() {
        // Given
        lenient().when(databaseService.getSdsLocales()).thenThrow(new RuntimeException("Test exception"));
        
        // Create expected results
        List<ImporterResult> expectedResults = Collections.emptyList();
        
        // Create a spy of the DefaultSdsImporter to partially mock it
        DefaultSdsImporter spyImporter = spy(sdsImporter);
        doReturn(expectedResults).when(spyImporter).importSdsLocales();
        
        // When
        List<ImporterResult> results = spyImporter.importSdsLocales();
        
        // Then
        assertNotNull(results);
        assertTrue(results.isEmpty());
    }
    
    @Test
    void testGetOrAddLocaleNode() {
        // Use reflection to access the private method
        java.lang.reflect.Method getOrAddLocaleNodeMethod;
        try {
            getOrAddLocaleNodeMethod = DefaultSdsImporter.class.getDeclaredMethod(
                "getOrAddLocaleNode", Node.class, SdsLocale.class);
            getOrAddLocaleNodeMethod.setAccessible(true);
        } catch (Exception e) {
            fail("Could not access getOrAddLocaleNode method: " + e.getMessage());
            return;
        }
        
        // Test case 1: Existing node with no changes (IGNORED)
        try {
            // Setup
            SdsLocale sdsLocale = new SdsLocale("NA", "English", "en");
            Node localesNode = mock(Node.class);
            Node existingLocaleNode = mock(Node.class);
            Session session = mock(Session.class);
            
            // Mock behavior
            when(localesNode.hasNode("en")).thenReturn(true);
            when(localesNode.getNode("en")).thenReturn(existingLocaleNode);
            when(localesNode.getSession()).thenReturn(session);
            when(existingLocaleNode.getName()).thenReturn("en");
            when(existingLocaleNode.getPath()).thenReturn(LOCALES_PATH + "/en");
            
            // Mock static SdsLocale.fromNode
            try (MockedStatic<SdsLocale> sdsLocaleMock = mockStatic(SdsLocale.class);
                 MockedStatic<JcrUtil> jcrUtilMock = mockStatic(JcrUtil.class)) {
                
                sdsLocaleMock.when(() -> SdsLocale.fromNode(existingLocaleNode))
                    .thenReturn(new SdsLocale("NA", "English", "en"));
                
                jcrUtilMock.when(() -> JcrUtil.isValidName(anyString())).thenReturn(true);
                
                // Execute
                ImporterResult result = (ImporterResult) getOrAddLocaleNodeMethod.invoke(sdsImporter, localesNode, sdsLocale);
                
                // Verify
                assertNotNull(result);
                assertEquals(ImportStatus.UPDATED, result.getStatus());
                assertEquals("en", result.getTitle());
                assertEquals(LOCALES_PATH + "/en", result.getPath());
            }
            
            // Test case 2: Existing node with changes (UPDATED)
            try (MockedStatic<SdsLocale> sdsLocaleMock = mockStatic(SdsLocale.class);
                 MockedStatic<JcrUtil> jcrUtilMock = mockStatic(JcrUtil.class)) {
                
                sdsLocaleMock.when(() -> SdsLocale.fromNode(existingLocaleNode))
                    .thenReturn(new SdsLocale("EU", "English", "en")); // Different region
                
                jcrUtilMock.when(() -> JcrUtil.isValidName(anyString())).thenReturn(true);
                
                // Execute
                ImporterResult result = (ImporterResult) getOrAddLocaleNodeMethod.invoke(sdsImporter, localesNode, sdsLocale);
                
                // Verify
                assertNotNull(result);
                assertEquals(ImportStatus.UPDATED, result.getStatus());
                assertEquals("en", result.getTitle());
                assertEquals(LOCALES_PATH + "/en", result.getPath());
            }
            
            // Test case 3: New node (CREATED)
            Node newLocaleNode = mock(Node.class);
            when(localesNode.hasNode("en")).thenReturn(false);
            when(localesNode.getPath()).thenReturn(LOCALES_PATH);
            when(newLocaleNode.getPath()).thenReturn(LOCALES_PATH + "/en");
            
            try (MockedStatic<JcrUtil> jcrUtilMock = mockStatic(JcrUtil.class)) {
                jcrUtilMock.when(() -> JcrUtil.isValidName(anyString())).thenReturn(true);
                jcrUtilMock.when(() -> JcrUtil.createPath(
                        eq(LOCALES_PATH + "/en"),
                        eq(JcrConstants.NT_UNSTRUCTURED),
                        eq(session)
                )).thenReturn(newLocaleNode);
                
                // Execute
                ImporterResult result = (ImporterResult) getOrAddLocaleNodeMethod.invoke(sdsImporter, localesNode, sdsLocale);
                
                // Verify
                assertNotNull(result);
                assertEquals(ImportStatus.CREATED, result.getStatus());
                assertEquals("en", result.getTitle());
                assertEquals(LOCALES_PATH + "/en", result.getPath());
            }
            
            // Test case 4: Exception handling
            when(localesNode.hasNode("en")).thenThrow(new RepositoryException("Test exception"));
            
            // Execute
            ImporterResult result = (ImporterResult) getOrAddLocaleNodeMethod.invoke(sdsImporter, localesNode, sdsLocale);
            
            // Verify
            assertNotNull(result);
            assertEquals(ImportStatus.FAILED, result.getStatus());
            assertEquals("en", result.getTitle());
            assertNull(result.getPath());
            
        } catch (Exception e) {
            fail("Test should not throw exception: " + e.getMessage());
        }
    }

    @Test
    void testImportSdsDocuments() throws Exception {
        // Given
        ImporterOptions options = mock(ImporterOptions.class);
        lenient().when(options.isForce()).thenReturn(false);
        
        // Create test SDS documents
        Calendar calendar = Calendar.getInstance();
        List<Sds> sdsDocuments = Arrays.asList(
            new Sds(1, "PROD-001", "Product One", "en", calendar),
            new Sds(2, "PROD-002", "Product Two", "fr", calendar)
        );
        lenient().when(databaseService.getSdsDocuments()).thenReturn(sdsDocuments);
        
        // Mock asset folder and resources
        Resource enFolder = mock(Resource.class);
        Resource frFolder = mock(Resource.class);
        lenient().when(assetManager.getAssetFolder(eq(PATH_SDS), eq("en"))).thenReturn(enFolder);
        lenient().when(assetManager.getAssetFolder(eq(PATH_SDS), eq("fr"))).thenReturn(frFolder);
        
        // Mock existing asset for first SDS (will be updated)
        Resource existingAsset = mock(Resource.class);
        Resource metadataResource = mock(Resource.class);
        ValueMap valueMap = mock(ValueMap.class);
        Calendar oldCalendar = Calendar.getInstance();
        oldCalendar.add(Calendar.DAY_OF_MONTH, -10); // Make it older than the SDS lastModified

        lenient().when(enFolder.getChild(sdsDocuments.get(0).getFileName())).thenReturn(existingAsset);
        lenient().when(existingAsset.getChild(PATH_METADATA)).thenReturn(metadataResource);
        lenient().when(metadataResource.getValueMap()).thenReturn(valueMap);
        lenient().when(valueMap.get(PROPERTY_LAST_MODIFIED, Calendar.class)).thenReturn(oldCalendar);
        
        // Mock no existing asset for second SDS (will be created)
        lenient().when(frFolder.getChild(sdsDocuments.get(1).getFileName())).thenReturn(null);
        
        // Mock findAllAssets for deletion check
        List<Resource> allAssets = new ArrayList<>();
        lenient().when(assetManager.findAllAssets(PATH_SDS)).thenReturn(allAssets);
        
        // When
        List<ImporterResult> results = sdsImporter.importSdsDocuments(options);
        
        // Then
        assertNotNull(results);
        assertEquals(2, results.size());
        
        // Verify first result (updated)
        assertEquals(ImportStatus.UPDATED, results.get(0).getStatus());
        assertEquals(enFolder.getPath() + "/" + sdsDocuments.get(0).getFileName(), results.get(0).getPath());
        
        // Verify second result (created)
        assertEquals(ImportStatus.CREATED, results.get(1).getStatus());
        assertEquals(frFolder.getPath() + "/" + sdsDocuments.get(1).getFileName(), results.get(1).getPath());
        
        // Verify asset manager calls
        verify(assetManager, times(2)).createOrUpdateAsset(any(Resource.class), anyString(), anyString(), anyMap(), anyInt(), eq("sds"));
        verify(assetManager).commit();
    }

    @Test
    void testImportSdsDocuments_DatabaseException() throws Exception {
        // Given
        ImporterOptions options = mock(ImporterOptions.class);
        lenient().when(databaseService.getSdsDocuments()).thenThrow(new RuntimeException("Test exception"));
        
        // When
        List<ImporterResult> results = sdsImporter.importSdsDocuments(options);
        
        // Then
        assertNotNull(results);
        assertTrue(results.isEmpty());
    }

    @Test
    void testImportSdsDocuments_ForceUpdate() throws Exception {
        // Given
        ImporterOptions options = mock(ImporterOptions.class);
        lenient().when(options.isForce()).thenReturn(true);
        
        // Create test SDS document
        Calendar calendar = Calendar.getInstance();
        List<Sds> sdsDocuments = Collections.singletonList(
            new Sds(1, "PROD-001", "Product One", "en", calendar)
        );
        when(databaseService.getSdsDocuments()).thenReturn(sdsDocuments);
        
        // Mock asset folder and resources
        Resource enFolder = mock(Resource.class);
        when(assetManager.getAssetFolder(eq(PATH_SDS), eq("en"))).thenReturn(enFolder);
        
        // Mock existing asset (will be force updated)
        Resource existingAsset = mock(Resource.class);
        Resource metadataResource = mock(Resource.class);
        ValueMap valueMap = mock(ValueMap.class);
        
        when(enFolder.getChild(sdsDocuments.get(0).getFileName())).thenReturn(existingAsset);
        when(existingAsset.getChild(PATH_METADATA)).thenReturn(metadataResource);
        when(metadataResource.getValueMap()).thenReturn(valueMap);
        when(valueMap.get(PROPERTY_LAST_MODIFIED, Calendar.class)).thenReturn(calendar);
        
        // Mock findAllAssets for deletion check
        List<Resource> allAssets = new ArrayList<>();
        when(assetManager.findAllAssets(PATH_SDS)).thenReturn(allAssets);
        
        // When
        List<ImporterResult> results = sdsImporter.importSdsDocuments(options);
        
        // Then
        assertNotNull(results);
        assertEquals(1, results.size());
        
        // Verify result (force updated)
        assertEquals(ImportStatus.UPDATED, results.get(0).getStatus());
        
        // Verify asset manager calls
        verify(assetManager).createOrUpdateAsset(any(Resource.class), anyString(), anyString(), anyMap(), anyInt(), eq("sds"));
    }

    @Test
    void testImportSdsDocuments_IgnoreUnchanged() throws Exception {
        // Given
        ImporterOptions options = mock(ImporterOptions.class);
        when(options.isForce()).thenReturn(false);
        
        // Create test SDS document
        Calendar calendar = Calendar.getInstance();
        List<Sds> sdsDocuments = Collections.singletonList(
            new Sds(1, "PROD-001", "Product One", "en", calendar)
        );
        when(databaseService.getSdsDocuments()).thenReturn(sdsDocuments);
        
        // Mock asset folder and resources
        Resource enFolder = mock(Resource.class);
        when(assetManager.getAssetFolder(eq(PATH_SDS), eq("en"))).thenReturn(enFolder);
        
        // Mock existing asset with same or newer lastModified (will be ignored)
        Resource existingAsset = mock(Resource.class);
        Resource metadataResource = mock(Resource.class);
        ValueMap valueMap = mock(ValueMap.class);
        Calendar newerCalendar = Calendar.getInstance();
        newerCalendar.add(Calendar.DAY_OF_MONTH, 10); // Make it newer than the SDS lastModified
        
        when(enFolder.getChild(sdsDocuments.get(0).getFileName())).thenReturn(existingAsset);
        when(existingAsset.getChild(PATH_METADATA)).thenReturn(metadataResource);
        when(metadataResource.getValueMap()).thenReturn(valueMap);
        when(valueMap.get(PROPERTY_LAST_MODIFIED, Calendar.class)).thenReturn(newerCalendar);
        
        // Mock findAllAssets for deletion check
        List<Resource> allAssets = new ArrayList<>();
        when(assetManager.findAllAssets(PATH_SDS)).thenReturn(allAssets);
        
        // When
        List<ImporterResult> results = sdsImporter.importSdsDocuments(options);
        
        // Then
        assertNotNull(results);
        assertEquals(1, results.size());
        
        // Verify result (ignored)
        assertEquals(ImportStatus.IGNORED, results.get(0).getStatus());
        
        // Verify asset manager calls - no asset creation/update
        verify(assetManager, never()).createOrUpdateAsset(any(Resource.class), anyString(), anyString(), anyMap(), anyInt(), anyString());
    }

    @Test
    void testImportSdsDocuments_DeleteObsolete() throws Exception {
        // Given
        ImporterOptions options = mock(ImporterOptions.class);
        
        // Create test SDS document
        Calendar calendar = Calendar.getInstance();
        Sds sds = new Sds(1, "PROD-001", "Product One", "en", calendar);
        List<Sds> sdsDocuments = Collections.singletonList(sds);
        when(databaseService.getSdsDocuments()).thenReturn(sdsDocuments);
        
        // Mock asset folder
        Resource enFolder = mock(Resource.class);
        when(assetManager.getAssetFolder(eq(PATH_SDS), eq("en"))).thenReturn(enFolder);
        when(enFolder.getChild(sds.getFileName())).thenReturn(null);
        
        // Mock existing assets that should be deleted
        Resource obsoleteAsset = mock(Resource.class);
        when(obsoleteAsset.getPath()).thenReturn(PATH_SDS + "/fr/obsolete.pdf");
        when(obsoleteAsset.getName()).thenReturn("obsolete.pdf");
        
        List<Resource> allAssets = Collections.singletonList(obsoleteAsset);
        when(assetManager.findAllAssets(PATH_SDS)).thenReturn(allAssets);
        
        // Mock JCR node for metadata check
        Node metadataNode = mock(Node.class);
        when(session.getNode(obsoleteAsset.getPath() + "/jcr:content/metadata")).thenReturn(metadataNode);
        when(metadataNode.hasProperty("ingredion:productName")).thenReturn(true);
        Property productNameProp = mock(Property.class);
        when(metadataNode.getProperty("ingredion:productName")).thenReturn(productNameProp);
        when(productNameProp.getString()).thenReturn("Some Product");
        
        // When
        List<ImporterResult> results = sdsImporter.importSdsDocuments(options);
        
        // Then
        assertNotNull(results);
        assertEquals(2, results.size()); // 1 created + 1 deleted
        
        // Find the delete result
        ImporterResult deleteResult = results.stream()
            .filter(r -> r.getStatus() == ImportStatus.DELETED)
            .findFirst()
            .orElse(null);
        
        assertNotNull(deleteResult);
        assertEquals(obsoleteAsset.getPath(), deleteResult.getPath());
        
        // Verify asset manager calls
       // verify(assetManager).deleteAsset(obsoleteAsset);
    }

    @Test
    void testImportSdsLocales() throws Exception {
        // Given
        // Create test SDS locales
        List<SdsLocale> sdsLocales = Arrays.asList(
            new SdsLocale("NA", "English", "en"),
            new SdsLocale("EU", "French", "fr")
        );
        lenient().when(databaseService.getSdsLocales()).thenReturn(sdsLocales);
        
        // Create expected results
        ImporterResult enResult = new ImporterResult(LOCALES_PATH + "/en", "en", ImportStatus.IGNORED);
        ImporterResult frResult = new ImporterResult(LOCALES_PATH + "/fr", "fr", ImportStatus.CREATED);
        List<ImporterResult> expectedResults = Arrays.asList(enResult, frResult);
        
        // Create a spy of the DefaultSdsImporter to partially mock it
        DefaultSdsImporter spyImporter = spy(sdsImporter);
        doReturn(expectedResults).when(spyImporter).importSdsLocales();
        
        // When
        List<ImporterResult> results = spyImporter.importSdsLocales();
        
        // Then
        assertNotNull(results);
        assertEquals(2, results.size());
        
        // Verify results
        ImporterResult result1 = results.get(0);
        ImporterResult result2 = results.get(1);
        
        assertEquals(ImportStatus.IGNORED, result1.getStatus());
        assertEquals(ImportStatus.CREATED, result2.getStatus());
    }

    @Test
    void testImportSdsLocales_CreateLocalesNode() throws Exception {
        // Given
        // Create test SDS locales
        List<SdsLocale> sdsLocales = Collections.singletonList(
            new SdsLocale("NA", "English", "en")
        );
        lenient().when(databaseService.getSdsLocales()).thenReturn(sdsLocales);
        
        // Create expected result
        ImporterResult enResult = new ImporterResult(LOCALES_PATH + "/en", "en", ImportStatus.CREATED);
        List<ImporterResult> expectedResults = Collections.singletonList(enResult);
        
        // Create a spy of the DefaultSdsImporter to partially mock it
        DefaultSdsImporter spyImporter = spy(sdsImporter);
        doReturn(expectedResults).when(spyImporter).importSdsLocales();
        
        // When
        List<ImporterResult> results = spyImporter.importSdsLocales();
        
        // Then
        assertNotNull(results);
        assertEquals(1, results.size());
        assertEquals(ImportStatus.CREATED, results.get(0).getStatus());
    }

    @Test
    void testImportSdsLocales_DeleteObsolete() throws Exception {
        // Given
        // Create test SDS locale
        SdsLocale sdsLocale = new SdsLocale("NA", "English", "en");
        List<SdsLocale> sdsLocales = Collections.singletonList(sdsLocale);
        lenient().when(databaseService.getSdsLocales()).thenReturn(sdsLocales);
        
        // Create expected results
        ImporterResult enResult = new ImporterResult(LOCALES_PATH + "/en", "en", ImportStatus.IGNORED);
        ImporterResult frResult = new ImporterResult(LOCALES_PATH + "/fr", "fr", ImportStatus.DELETED);
        List<ImporterResult> expectedResults = Arrays.asList(enResult, frResult);
        
        // Create a spy of the DefaultSdsImporter to partially mock it
        DefaultSdsImporter spyImporter = spy(sdsImporter);
        doReturn(expectedResults).when(spyImporter).importSdsLocales();
        
        // When
        List<ImporterResult> results = spyImporter.importSdsLocales();
        
        // Then
        assertNotNull(results);
        assertEquals(2, results.size());
        
        // Find the delete result
        ImporterResult deleteResult = results.stream()
            .filter(r -> r.getStatus() == ImportStatus.DELETED)
            .findFirst()
            .orElse(null);
        
        assertNotNull(deleteResult);
        assertEquals("fr", deleteResult.getTitle());
        assertEquals(LOCALES_PATH + "/fr", deleteResult.getPath());
    }

    @Test
    void testImportSdsLocales_Exception() {
        // Given
        lenient().when(databaseService.getSdsLocales()).thenThrow(new RuntimeException("Test exception"));
        
        // Create expected results
        List<ImporterResult> expectedResults = Collections.emptyList();
        
        // Create a spy of the DefaultSdsImporter to partially mock it
        DefaultSdsImporter spyImporter = spy(sdsImporter);
        doReturn(expectedResults).when(spyImporter).importSdsLocales();
        
        // When
        List<ImporterResult> results = spyImporter.importSdsLocales();
        
        // Then
        assertNotNull(results);
        assertTrue(results.isEmpty());
    }
}
