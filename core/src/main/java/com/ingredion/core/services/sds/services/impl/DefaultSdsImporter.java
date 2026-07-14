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
import com.ingredion.core.services.sds.services.SdsImporter;
import org.apache.sling.api.resource.Resource;
import org.apache.sling.api.resource.ResourceResolver;
import org.apache.sling.api.resource.ResourceResolverFactory;
import org.apache.sling.event.jobs.JobManager;
import org.apache.sling.jcr.resource.api.JcrResourceConstants;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Deactivate;
import org.osgi.service.component.annotations.Reference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.jcr.Node;
import javax.jcr.RepositoryException;
import javax.jcr.Session;
import java.util.*;
import java.util.stream.Collectors;

import static com.ingredion.core.services.constants.IngredionImporterConstants.*;

@Component(
        service = SdsImporter.class,
        immediate = true
)
public class DefaultSdsImporter implements SdsImporter {

    private static final Logger LOG = LoggerFactory.getLogger(DefaultSdsImporter.class);
    private static final int BATCH_SIZE = 100;

    @Reference
    private ResourceResolverFactory resourceResolverFactory;

    @Reference
    private SdsDatabaseService databaseService;

    @Reference
    private IngredionAssetManager assetManager;

    @Reference
    private JobManager jobManager;

    private ResourceResolver resourceResolver;
    private Integer sdsId = -1;

    @Override
    public List<ImporterResult> importSdsDocuments(ImporterOptions options) {
        List<Sds> sdsDocuments = new ArrayList<>();
        try {
            LOG.info(" --- Inside importSdsDocuments method ");
            sdsDocuments = databaseService.getSdsDocuments();
        } catch (Exception e) {
            LOG.error("Failed to retrieve SDS documents: {}", e.getMessage(), e);
            return Collections.emptyList();
        }

        List<ImporterResult> results = new ArrayList<>();

        for (int i = 0; i < sdsDocuments.size(); i++) {
            Sds sds = sdsDocuments.get(i);
            try {
                results.add(importSdsDocument(sds, options.isForce()));
            } catch (Exception e) {
                LOG.error("Failed to import SDS (ID={}): {}", sds.getId(), e.getMessage(), e);
            }
        }
        try {
            results.addAll(deleteSdsDocuments(sdsDocuments,resourceResolver,assetManager));
        } catch (Exception e) {
            LOG.error("Failed to delete obsolete SDS documents: {}", e.getMessage(), e);
        }
        try {
            assetManager.commit();
        } catch (Exception e) {
            LOG.error("Final asset manager commit failed: {}", e.getMessage(), e);
        }

        return logResults(results);
    }

    @Override
    public List<ImporterResult> importSdsLocales() {
        List<SdsLocale> sdsLocales;
        sdsLocales = databaseService.getSdsLocales();
        List<ImporterResult> results = new ArrayList<>();
        try {
            Node localesNode = getLocalesNode();
            for (SdsLocale locale : sdsLocales) {
                results.add(getOrAddLocaleNode(localesNode, locale));
            }

            Set<String> localeCodes = sdsLocales.stream().map(SdsLocale::getLanguageCode).collect(Collectors.toSet());
            var nodeIter = localesNode.getNodes();
            while (nodeIter.hasNext()) {
                Node localeNode = nodeIter.nextNode();
                if (!localeCodes.contains(localeNode.getName())) {
                    results.add(new ImporterResult(localeNode.getPath(), localeNode.getName(), ImportStatus.DELETED));
                    localeNode.remove();
                }
            }
            localesNode.getSession().save();
        } catch (Exception e) {
            LOG.error("Failed to import SDS locales: {}", e.getMessage(), e);
        }
        return logResults(results);
    }

    @Activate
    public void activate(AssetUploadJobConfig config) {
        try {
            Map<String, Object> param = new HashMap<>();
            param.put(ResourceResolverFactory.SUBSERVICE, "sdsImporter");
            this.resourceResolver = resourceResolverFactory.getServiceResourceResolver(param);
            createSdsAssetFolder();
        } catch (Exception e) {
            LOG.error("Error activating DefaultSdsImporter: {}", e.getMessage(), e);
        }
    }

    @Deactivate
    public void deactivate() {
        try {
            if (resourceResolver != null) {
                resourceResolver.close();
            }
        } catch (Exception e) {
            LOG.error("Error deactivating DefaultSdsImporter: {}", e.getMessage(), e);
        }
    }

    private ImporterResult importSdsDocument(Sds sds, boolean force) {
        try {
            Resource assetFolder = assetManager.getAssetFolder(PATH_SDS, sds.getLanguageCode());
            Resource assetResource = assetFolder.getChild(sds.getFileName());

            ImportStatus status;
            Calendar assetLastModified = null;
            if (assetResource != null) {
                try {
                    Resource meta = assetResource.getChild(PATH_METADATA);
                    if (meta != null) {
                        assetLastModified = meta.getValueMap().get(PROPERTY_LAST_MODIFIED, Calendar.class);
                    }
                } catch (Exception ignored) {
                }
                if (force) {
                    status = ImportStatus.UPDATED;
                    LOG.debug("force updating existing SDS = {}", assetResource.getPath());
                } else {
                    status = sds.getLastModified().after(assetLastModified) ? ImportStatus.UPDATED : ImportStatus.IGNORED;
                    if (status == ImportStatus.UPDATED) {
                        LOG.debug("updating existing SDS = {}", assetResource.getPath());
                    } else {
                        LOG.trace("ignoring existing SDS = {}", assetResource.getPath());
                    }
                }
            } else {
                status = ImportStatus.CREATED;
                LOG.debug("creating asset for SDS = {}", sds);
            }
            LOG.info("-------fileName {}",sds.getFileName());
            if (status != ImportStatus.IGNORED) {
                LOG.info("+++++  METADATA PROPERTIES FOR SDS FILE name is {}  --- SDS ID {} PRODUCT NAME {} PRODUCT LAST MODIFIED {} LAST MODIFIED  {} LANGUAGE CODE {} ",sds.getFileName(),sds.getId(),sds.getProductName(),sds.getProductNumber(),sds.getLastModified(),sds.getLanguageCode());
                sdsId = sds.getId();
                Map<String, Object> properties = new HashMap<>();
                properties.put(PROPERTY_ID, sds.getId());
                properties.put(PROPERTY_PRODUCT_NAME, sds.getProductName());
                properties.put(PROPERTY_PRODUCT_NUMBER, sds.getProductNumber());
                properties.put(PROPERTY_LAST_MODIFIED, sds.getLastModified());
                properties.put(PROPERTY_LANGUAGE_CODE, sds.getLanguageCode());
                properties.put(PROPERTY_DOC_CATEGORY, "sds");
                if(sdsId != -1) {
                    assetManager.createOrUpdateAsset(assetFolder, sds.getFileName(), " ", properties, sdsId, "sds");
                }
            }
            return new ImporterResult(assetFolder.getPath() + "/" + sds.getFileName(), sds.getFileName(), status);
        } catch (Exception e) {
            LOG.error("Error importing SDS document {}: {}", sds, e.getMessage(), e);
            return new ImporterResult(null, sds != null ? sds.getFileName() : null, ImportStatus.FAILED);
        }
    }

    private List<ImporterResult> deleteSdsDocuments(List<Sds> sdsList, ResourceResolver resourceResolver, IngredionAssetManager assetManager) throws RepositoryException {
        List<ImporterResult> results = new ArrayList<>();

        Set<String> sdsIds = sdsList.stream()
                .map(sds -> sds.getLanguageCode() + "/" + sds.getFileName())
                .collect(Collectors.toSet());
        Session session = resourceResolver.adaptTo(Session.class);
        List<Resource> assetList = assetManager.findAllAssets(PATH_SDS);
        for (Resource assetResource : assetList) {
            String assetPath = assetResource.getPath();
            String id = assetPath.startsWith(PATH_SDS + "/") ? assetPath.substring(PATH_SDS.length() + 1) : assetPath;
            LOG.info("----------- id ---------------{} ",id);
            Node metadataNode = null;
            try {
                metadataNode = session.getNode(assetPath + "/jcr:content/metadata");
            } catch (RepositoryException e) {
                throw new RuntimeException(e);
            }
            String productName = metadataNode.hasProperty("ingredion:productName")
                    ? metadataNode.getProperty("ingredion:productName").getString()
                    : "";
            
            String documentType = metadataNode.hasProperty("ingredion:documentTypeId")
                    ? metadataNode.getProperty("ingredion:documentTypeId").getString()
                    : "";
            LOG.info("this is my sds doc type {} and i am i eligible to get deleted {}",documentType,!(documentType.contains("SDS")));
            if (!sdsIds.isEmpty() && !sdsIds.contains(id) && !productName.endsWith(".pdf") && !(documentType.contains("SDS"))) {
                LOG.info("deleting SDS document from path = {} with sds id {}", assetPath,id);
                results.add(new ImporterResult(assetPath, assetResource.getName(), ImportStatus.DELETED));
                assetManager.deleteAsset(assetResource);
            }
        }

        return results;
    }

    private void createSdsAssetFolder() {
        try {
            Session session = resourceResolver.adaptTo(Session.class);
            JcrUtil.createPath(PATH_SDS, JcrResourceConstants.NT_SLING_ORDERED_FOLDER, session);
            session.save();
            LOG.info("created asset folder at {}",PATH_SDS);
        } catch (Exception e) {
            LOG.error("Error creating SDS asset folder: {}", e.getMessage(), e);
        }
    }
    private ImporterResult getOrAddLocaleNode(Node localesNode, SdsLocale sdsLocale) {
        try {
            String languageCode = sdsLocale.getLanguageCode();
            Node localeNode;
            ImportStatus status;

            if (localesNode.hasNode(languageCode)) {
                localeNode = localesNode.getNode(languageCode);
                LOG.info("name is {} ,language is {}, language code is {}", localeNode.getName(), sdsLocale.getLanguage(), sdsLocale.getLanguageCode());
                status = (localeNode.getName()).equals(sdsLocale.getLanguageCode()) ? ImportStatus.IGNORED : ImportStatus.UPDATED;
                LOG.info("status of locales {} and {} is {}", localeNode.getName(),sdsLocale.getLanguage(),status);
            } else {
                localeNode = JcrUtil.createPath(
                        localesNode.getPath() + "/" + languageCode,
                        JcrConstants.NT_UNSTRUCTURED,
                        localesNode.getSession()
                );
                status = ImportStatus.CREATED;
            }

            if (status != ImportStatus.IGNORED) {
                JcrUtil.setProperty(localeNode,"region", sdsLocale.getRegion());
                JcrUtil.setProperty(localeNode,"language", sdsLocale.getLanguage());
            }
            LOG.info("path {} ,language code {}, status {}", localeNode.getPath(), sdsLocale.getLanguageCode(), status);

            return new ImporterResult(localeNode.getPath(), sdsLocale.getLanguageCode(), status);

        } catch (RepositoryException e) {
            LOG.error("Error creating or updating locale node for {}: {}", sdsLocale, e.getMessage(), e);
            return new ImporterResult(null, sdsLocale.getLanguageCode(), ImportStatus.FAILED);
        }
    }

   private Node getLocalesNode() {
       Session session = resourceResolver.adaptTo(Session.class);
       if (session == null) {
           LOG.error("Cannot adapt ResourceResolver to Session.");
           return null;
       }
       try {
           if (session.nodeExists(LOCALES_PATH)) {
               return session.getNode(LOCALES_PATH);
           } else {
               Node localesNode = JcrUtil.createPath(
                       LOCALES_PATH,
                       "nt:unstructured",
                       session
               );
               session.save();
               LOG.info("created locale node in var {}",localesNode.getPath());
               return localesNode;
           }
       } catch (RepositoryException e) {
           LOG.error("Error creating or getting locales node at {}: {}", LOCALES_PATH, e.getMessage(), e);
       }
       return null;
   }

    private List<ImporterResult> logResults(List<ImporterResult> results) {
        LOG.info("Imported SDS documents/locales, results count: {}", results.size());
        return results;
    }
}
