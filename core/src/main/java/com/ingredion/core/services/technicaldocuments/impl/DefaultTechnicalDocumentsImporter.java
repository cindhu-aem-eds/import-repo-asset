package com.ingredion.core.services.technicaldocuments.impl;

import com.adobe.xfa.ut.StringUtils;
import com.ingredion.core.services.asset.IngredionAssetManager;

import com.ingredion.core.services.constants.IngredionImporterConstants;
import com.ingredion.core.services.enums.ImportStatus;
import com.ingredion.core.services.options.ImporterOptions;
import com.ingredion.core.services.result.ImporterResult;
import com.ingredion.core.services.sharepoint.IngredionSharePointService;
import com.ingredion.core.services.taxonomy.models.Region;
import com.ingredion.core.services.taxonomy.models.TechnicalDocument;
import com.ingredion.core.services.taxonomy.models.TechnicalDocumentAsset;
import com.ingredion.core.services.technicaldocuments.TechnicalDocumentsImporter;
import org.apache.sling.api.resource.Resource;
import org.osgi.service.component.annotations.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;

import static com.ingredion.core.services.constants.IngredionImporterConstants.*;

@Component(
        service = TechnicalDocumentsImporter.class,
        immediate = true
)
public class DefaultTechnicalDocumentsImporter implements TechnicalDocumentsImporter {

    private static final Logger LOG = LoggerFactory.getLogger(DefaultTechnicalDocumentsImporter.class);
    private static final int BATCH_SIZE = 100;
    private String docUrl = "";
    private String url = "";
    private Integer sdsId = -1;

    @Reference(cardinality = ReferenceCardinality.MULTIPLE, policy = ReferencePolicy.DYNAMIC)
    private final List<IngredionSharePointService> sharePointServices = new CopyOnWriteArrayList<>();

    @Reference
    private IngredionAssetManager assetManager;

    @Override
    public List<ImporterResult> importTechnicalDocuments(ImporterOptions options) {
        List<ImporterResult> results = new ArrayList<>();
        int count = 0;

        for (IngredionSharePointService sharePointService : sharePointServices) {
            LOG.info("Region name {}",sharePointService.getRegion().getName());
            try {
                List<TechnicalDocument> technicalDocuments = sharePointService.getTechnicalDocuments();
                LOG.info("Technical Documents List: {}",technicalDocuments.toArray());
                Region region = sharePointService.getRegion();
                Map<Integer , TechnicalDocumentAsset> aemTechnicalDocuments= assetManager.getTechnicalDocumentAssetsCon(region);
                
                for (TechnicalDocument technicalDocument : technicalDocuments) {
                    try {
                    	LOG.info("Iterating Technical Document:{}",technicalDocument);
                        if (options.getAssetLimit() == -1 || count < options.getAssetLimit()) {
                            if (count % BATCH_SIZE == 0) {
                                try {
                                    assetManager.commit();
                                } catch (Exception e) {
                                    LOG.error("Error committing asset manager batch: {}", e.getMessage(), e);
                                }
                            }
                            results.add(importTechnicalDocument(aemTechnicalDocuments, region, technicalDocument, options.isForce()));
                            count++;
                        }
                    } catch (Exception e) {
                        LOG.error("Error importing technical document (id={}): {}", technicalDocument.getId(), e.getMessage(), e);
                    }
                }

                try {
                	LOG.info("Inside try method of deleteDocuemnts: {}");
                    results.addAll(deleteTechnicalDocuments(region, technicalDocuments));
                } catch (Exception e) {
                    LOG.error("Error deleting technical documents: {}", e.getMessage(), e);
                }
            } catch (Exception e) {
                LOG.error("Error processing sharePointService {}: {}", sharePointService != null ? sharePointService.getRegion() : "unknown", e.getMessage(), e);
            }
        }

        try {
            assetManager.commit();
        } catch (Exception e) {
            LOG.error("Error committing asset manager: {}", e.getMessage(), e);
        }

        return logResults(results);
    }

    public synchronized void bindIngredionSharePointService(IngredionSharePointService sharePointService) {
        LOG.info("Adding sharepoint service for region = {}", sharePointService.getRegion().getTitle());
        sharePointServices.add(sharePointService);
    }

    public synchronized void unbindIngredionSharePointService(IngredionSharePointService sharePointService) {
        LOG.info("Removing sharepoint service for region = {}", sharePointService.getRegion().getTitle());
        sharePointServices.remove(sharePointService);
    }

	private ImporterResult importTechnicalDocument(Map<Integer, TechnicalDocumentAsset> aemTechnicalDocuments,
			Region region, TechnicalDocument technicalDocument, boolean force) {
		LOG.info("INSIDE IMPORTING TECHNICAL DOCUMENT METHODS: {}");

		Resource regionFolder = assetManager.getAssetFolder( PATH_TECHNICAL_DOCUMENTS, region);
		String docTitle=technicalDocument.getTitle();
        String name = technicalDocument.getTitle().replaceAll(NON_VALID_CHARS, " ");
        
        LOG.info("the title of the document is 1 {}",technicalDocument.getTitle());
        Resource assetResource = null;
        String docType = String.valueOf(technicalDocument.getDocumentType());
        String docName = name.toUpperCase();
        ImportStatus status;
		LOG.debug("docName: {}, docType: {}", docName, docType);

		if (docType != null && (docType.contains("SDS") || docType.contains("MSDS"))) {
// SDS Handling
			TechnicalDocument sds = technicalDocument;
			Resource assetFolder = assetManager.getAssetFolder(PATH_SDS, sds.getLanguageCode());
			assetResource = assetFolder.getChild(name);

			if (assetResource != null) {
				Calendar assetLastModified = getAssetLastModified(assetResource);
				if (force) {
					status = ImportStatus.UPDATED;
					LOG.debug("Force updating existing SDS: {}", assetResource.getPath());
				} else {
					status = sds.getModified().after(assetLastModified) ? ImportStatus.UPDATED : ImportStatus.IGNORED;
					if (status == ImportStatus.UPDATED) {
						LOG.info("Updating existing SDS: {}", assetResource.getPath());
					} else {
						LOG.info("Ignoring existing SDS: {}", assetResource.getPath());
					}
				}
			} else {
				status = ImportStatus.CREATED;
				LOG.info("Creating new SDS asset: {}", sds);
			}

			Boolean isPublic = sds.isPublick();
			LOG.debug("SDS public flag: {} for document: {} type: {}", isPublic, docName, docType);

			if (status != ImportStatus.IGNORED && Boolean.TRUE.equals(isPublic)) {
				docUrl = sds.getUrl();

				if (!StringUtils.isEmpty(docUrl)) {
					String[] productNumber = new String[] { sds.getProductNumber() };

					Map<String, Object> properties = new HashMap<>();
					properties.put(PROPERTY_ID, sds.getId());
					properties.put(PROPERTY_PRODUCT_NAME, sds.getTitle());
					properties.put(PROPERTY_PRODUCT_NUMBER, productNumber);
					properties.put(PROPERTY_LAST_MODIFIED, sds.getModified());
					properties.put(PROPERTY_LANGUAGE_CODE, sds.getLanguageCode());
					properties.put(PROPERTY_DOC_CATEGORY, "sds");
					properties.put(PROPERTY_PUBLIC, sds.isPublick());
					properties.put(PROPERTY_EXTRANET, sds.isExtranet());
                    properties.put(PROPERTY_DOCUMENT_TYPE_ID, sds.getDocumentType() != null ? sds.getDocumentType().getTitle() : null);
                    
					assetManager.createOrUpdateAsset(assetFolder, name, docUrl, properties, sds.getId(), "sdsShare");
				} else {
					LOG.info("Input stream is null for SDS: {} | Status: {} | Folder: {}", docName, status,
							regionFolder.getPath());
				}
			}

			return new ImporterResult(assetFolder.getPath() + "/" + name, name, status);

		} else {
			LOG.info("INSIDE technical document block");
			name = name.replaceAll("[^a-zA-Z0-9 .()&,_-]+", " ").trim().replaceAll(" +", " ");
			TechnicalDocumentAsset aemtdasset = aemTechnicalDocuments.get(technicalDocument.getId());
			if (aemtdasset != null) {
			int lastSlashIndex = aemtdasset.getPath().lastIndexOf("/");

			String aemname = aemtdasset.getPath().substring(lastSlashIndex + 1);
			LOG.info("The sharepoint id and aem ids are {} and {}",technicalDocument.getId(),aemtdasset.getId());
			if (!aemname.equals(name) && aemtdasset != null) {
				LOG.info("INSIDE UPDATE ASSET METHOD name is {} aem path is {} spPath is {} ", aemname,
						aemtdasset.getPath(), technicalDocument.getUrl());
				LOG.info("this is aem name and aem name from path {} and {}", aemtdasset.getName(), aemname);
				LOG.info("INSIDE UPDATE ASSETUrl()");
				
				if(assetManager.deleteAssetPublish(aemtdasset.adaptTo(Resource.class))) {
                	LOG.info("pre-technical deleteAsset: {} ", aemtdasset.adaptTo(Resource.class).getPath());
                	assetManager.deleteAsset(aemtdasset.adaptTo(Resource.class));
                	LOG.info("post-technical deleteAsset: {}", aemtdasset.adaptTo(Resource.class).getPath());
                	status = ImportStatus.DELETED;
                }else {
                	LOG.info("no deleteAsset", aemtdasset.adaptTo(Resource.class).getPath());
                }
			}
			}
			// Technical Document Handling
            assetResource = regionFolder.getChild(name);
            if (assetResource != null) {
                if (force) {
                    status = ImportStatus.UPDATED;
                    LOG.info("Force updating existing technical document: {}", assetResource.getPath());
                } else {
                    Calendar lastModified = getAssetLastModified(assetResource);
                    status = technicalDocument.getModified().after(lastModified) ? ImportStatus.UPDATED : ImportStatus.IGNORED;
                    if (status == ImportStatus.UPDATED) {
                        LOG.info("Updating existing technical document: {}", assetResource.getPath());
                    } else {
                        LOG.info("Ignoring existing technical document: {}", assetResource.getPath());
                    }
                }
            } else {
                status = ImportStatus.CREATED;
                LOG.info("Creating new technical document: {}/{}", regionFolder.getPath(), name);
            }

            Boolean isPublic = technicalDocument.isPublick();
            if (docType == null) {
                LOG.debug("Document type is null for: {}", docName);
            }

            if (status != ImportStatus.IGNORED && Boolean.TRUE.equals(isPublic)) {
                url = technicalDocument.getUrl();
                LOG.debug("Import status: {} | Document: {}", status, docName);

                LOG.info("the title of the document is 2 {}",technicalDocument.getTitle());
                Map<String, Object> properties = new HashMap<>();
                properties.put(PROPERTY_ID, technicalDocument.getId());
                properties.put(PROPERTY_DOCUMENT_TYPE_ID, technicalDocument.getDocumentType() != null ? technicalDocument.getDocumentType().getTitle() : null);
                properties.put("ingredion:productIds", technicalDocument.getProducts().stream()
                        .map(p -> p.getId().toString()).toArray(String[]::new));
                properties.put(PROPERTY_LAST_MODIFIED, technicalDocument.getModified());
                properties.put(PROPERTY_DOC_CATEGORY, "technical");
                properties.put(PROPERTY_PUBLIC, technicalDocument.isPublick());
                properties.put(PROPERTY_EXTRANET, technicalDocument.isExtranet());
                properties.put("ingredion:title", technicalDocument.getTitle());
                LOG.info("ID {} , is public {} , is extranet {} name {} ",technicalDocument.getId(),technicalDocument.isPublick(),  technicalDocument.isExtranet(), name);

                if (!StringUtils.isEmpty(url)) {
                    assetManager.createOrUpdateAsset(regionFolder, name, url, properties, sdsId,"technicalDocuments");
                } else {
                    LOG.info("Input stream is null for document: {} | Status: {} | Folder: {}", docName, status, regionFolder.getPath());
                }
            }

            return new ImporterResult(regionFolder.getPath() + "/" + name, name, status);
        }
	}


    private List<ImporterResult> deleteTechnicalDocuments(Region region, List<TechnicalDocument> technicalDocuments) {
        List<ImporterResult> results = new ArrayList<>();
        try {
            Set<String> names = technicalDocuments.stream()
                    .map(td -> td.getTitle().replaceAll(IngredionImporterConstants.NON_VALID_CHARS, " "))
                    .collect(Collectors.toSet());
            LOG.info(" Sharepoint File Names: {}", names);
            Set<Integer> ids = technicalDocuments.stream()
            		.map(td -> td.getId())
            		.collect(Collectors.toSet());
            Set<String> allDocIds = sharePointServices.stream()
                    .flatMap(sps -> sps.getTechnicalDocuments().stream())
                    .map(techDoc -> techDoc.getId().toString())
                    .collect(Collectors.toSet());
            LOG.info(" Sharepoint File DocIds: {}", allDocIds);
            if(!names.isEmpty() && !allDocIds.isEmpty()) {
                assetManager.getSdsAssets().forEach(sds -> {
                    try {
                        String productName = sds.getMetadataValue("ingredion:productName");
                        if (productName != null && productName.endsWith(".pdf")) {
                            if (!names.contains(sds.getName()) &&
                                    !allDocIds.contains(sds.getMetadataValue("ingredion:id"))) {
                                LOG.info("deleting SDS Document = {}", sds.getPath());
                                results.add(new ImporterResult(sds.getPath(), sds.getName(), ImportStatus.DELETED));
                                assetManager.deleteAsset(sds.adaptTo(Resource.class));
                            }
                        }
                    } catch (Exception e) {
                        LOG.error("Error deleting SDS asset: {}", e.getMessage(), e);
                    }
                });

                assetManager.getTechnicalDocumentAssets(region).forEach(asset -> {
                    try {
                    		LOG.info("no delete: {} ", asset.getId().toString());
                        if (!ids.contains(asset.getId())) {
                            LOG.info("deleting technical document = {} asset name is {} ", asset.getPath(), asset.getName());
                            results.add(new ImporterResult(asset.getPath(), asset.getName(), ImportStatus.DELETED));
                            
                            if(assetManager.deleteAssetPublish(asset.adaptTo(Resource.class))) {
                            	LOG.info("pre-technical deleteAsset: {} ", asset.adaptTo(Resource.class).getPath());
                            	assetManager.deleteAsset(asset.adaptTo(Resource.class));
                            	LOG.info("post-technical deleteAsset: {}", asset.adaptTo(Resource.class).getPath());
                            }else {
                            	LOG.info("no deleteAsset", asset.adaptTo(Resource.class).getPath());
                            }
                            
                            
                        } else {
                            String assetName = asset.getName();
                            if (assetName != null && (assetName.toUpperCase().contains("SDS") || assetName.toUpperCase().contains("MSDS"))) {
                                LOG.info("************** deleting the sds documents under technical folder imported from share point **************** ");
                                LOG.info("deleting sds technical document = {} asset name {} ", asset.getPath(), asset.getName());
                                results.add(new ImporterResult(asset.getPath(), asset.getName(), ImportStatus.DELETED));
                                assetManager.deleteAsset(asset.adaptTo(Resource.class));
                            }
                        }
                    } catch (Exception e) {
                        LOG.error("Error deleting technical document asset: {}", e.getMessage(), e);
                    }
                });
            }
        } catch (Exception e) {
            LOG.error("Error in deleteTechnicalDocuments: {}", e.getMessage(), e);
        }
        return results;
    }
    
	private Calendar getAssetLastModified(Resource assetResource) {
		try {
			if (assetResource == null) {
				LOG.info("Asset Resource is null");
				return null;
			}
			Resource meta = assetResource.getChild("jcr:content/metadata");
			LOG.info("META PATH :{}",meta);
			if (meta == null) {
				LOG.info("Meta resource is nulL :{}", assetResource.getPath());
				return null;
			}
			Calendar date = meta.getValueMap().get("ingredion:lastModified", Calendar.class);
			LOG.info("Last Modified Date: {}", date);
			return date;

		} catch (Exception e) {
			LOG.warn("Error getting last modified date for resource: {}", e.getMessage(), e);
			return null;
		}

	}

	/*
	 * private Calendar getAssetLastModified(Resource assetResource) { try {
	 * Resource meta = assetResource != null ?
	 * assetResource.getChild("/jcr:content/metadata") : null;
	 * LOG.info("Meta Data path of assetResource: {}", meta);
	 * LOG.info("Last ModifiedDate of asset: {}",
	 * meta.getValueMap().get("ingredion:lastModified", Calendar.class)); return
	 * meta != null ? meta.getValueMap().get("ingredion:lastModified",
	 * Calendar.class) : null; } catch (Exception e) {
	 * LOG.warn("Error getting last modified date for resource: {}", e.getMessage(),
	 * e); return null; } }
	 */

    // Your logResults implementation, or use default logging.
    private List<ImporterResult> logResults(List<ImporterResult> results) {
        LOG.info("ImportCompleted: {} results", results.size());
        return results;
    }
}
