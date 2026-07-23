package com.ingredion.core.helpers;

import com.day.cq.dam.api.Asset;
import com.ingredion.core.bean.SdsDocumentView;
import com.ingredion.core.bean.TechnicalDocumentsView;
import com.ingredion.core.services.asset.IngredionAssetManager;
import com.ingredion.core.services.sds.models.SdsLocale;
import com.ingredion.core.services.sds.services.SdsLocaleService;
import com.ingredion.core.services.taxonomy.models.*;
import org.apache.commons.io.FileUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.sling.api.resource.Resource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.util.Collections;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public class IngredientAssets {

    protected final Logger log = LoggerFactory.getLogger(this.getClass());
    
    public List<TechnicalDocumentAsset> getTechnicalDocumentAssets(IngredionAssetManager assetManager, Region region, int productId) {
        List<TechnicalDocumentAsset> technicalDocumentAssets = new ArrayList<TechnicalDocumentAsset>();
        if (region != null && productId != 0) {
            try {
                technicalDocumentAssets = assetManager.getTechnicalDocumentAssets(region, productId).stream()
                        .filter(asset -> asset.getTechnicalDocument().getDocumentType() != null && asset.getTechnicalDocument().getDocumentType().isPublick()).collect(Collectors.toList());
            } catch (Exception e) {
                /*
                 * Do nothing. There is a known issue with DefaultIngredionAssetManager
                 * and how it's handling some poorly imported documents.
                 * 
                 * Surrounding this call with a try/catch to handle IllegalStateExceptions
                 * more gracefully
                */ 
                if (log.isWarnEnabled()) {
                    log.warn(e.getLocalizedMessage(), e);
                }
            }
        }
        return technicalDocumentAssets;
    }
    public List<Asset> getTechnicalDocuments(IngredionAssetManager assetManager, Region region, int productId, List<String> assetIds) {
        if (region != null && productId != 0) {
            try {
                return assetManager.getTechnicalDocuments(region, productId, assetIds);
            } catch (Exception e) {
                /*
                 * Do nothing. There is a known issue with DefaultIngredionAssetManager
                 * and how it's handling some poorly imported documents.
                 *
                 * Surrounding this call with a try/catch to handle IllegalStateExceptions
                 * more gracefully
                 */
                if (log.isWarnEnabled()) {
                    log.warn(e.getLocalizedMessage(), e);
                }
            }
        }
        return null;
    }
    public List<TechnicalDocumentAsset> getSelectedTechnicalDocumentAssets(IngredionAssetManager assetManager, List<String> assetIds, Region region, Integer productId) {
        List<TechnicalDocumentAsset> selectedTechnicalDocumentAssets = new ArrayList<TechnicalDocumentAsset>();
        List<TechnicalDocumentAsset> technicalDocumentAssets = getTechnicalDocumentAssets(assetManager, region, productId);
        if (assetIds != null) {
            if (region != null && productId != null) {
                for (String asset : assetIds) {
                    TechnicalDocumentAsset techDocs = technicalDocumentAssets.stream().filter(p -> p.getTechnicalDocument().getId().toString().equals(asset)).findFirst().orElse(null);
                    selectedTechnicalDocumentAssets.add(techDocs);
                }
            }
        }
        return selectedTechnicalDocumentAssets;
    }
    public List<Asset> getSelectedTechnicalDocuments(IngredionAssetManager assetManager, List<String> assetIds, Region region, Integer productId) {
        return getTechnicalDocuments(assetManager, region, productId, assetIds);
    }

    public List<SdsAsset> getSdsDocumentAssets(IngredionAssetManager assetManager, String productNumber) {
        List<SdsAsset> sdsDocumentAssets = new ArrayList<SdsAsset>();
        if (!StringUtils.isEmpty(productNumber)) {
            try {
                sdsDocumentAssets = assetManager.getSdsAssets(productNumber).stream().collect(Collectors.toList());
            } catch (Exception e) {
                /*
                 * Do nothing. There is a known issue with DefaultIngredionAssetManager
                 * and how it's handling some poorly imported documents.
                 * 
                 * Surrounding this call with a try/catch to handle IllegalStateExceptions
                 * more gracefully
                */ 
                if (log.isWarnEnabled()) {
                    log.warn(e.getLocalizedMessage(), e);
                }
            }
        }
        return sdsDocumentAssets;
    }
    public List<Asset> getSdsDocuments(IngredionAssetManager assetManager, String productNumber, List<String> assetIds) {
        List<SdsAsset> sdsDocumentAssets = new ArrayList<SdsAsset>();
        if (!StringUtils.isEmpty(productNumber)) {
            try {
                return assetManager.getSdsAssetList(productNumber, assetIds);
            } catch (Exception e) {
                /*
                 * Do nothing. There is a known issue with DefaultIngredionAssetManager
                 * and how it's handling some poorly imported documents.
                 *
                 * Surrounding this call with a try/catch to handle IllegalStateExceptions
                 * more gracefully
                 */
                if (log.isWarnEnabled()) {
                    log.warn(e.getLocalizedMessage(), e);
                }
            }
        }
        return null;
    }
    public List<SdsAsset> getSelectedSdsDocumentAssets(IngredionAssetManager assetManager, List<String> assetIds, String productNumber) {
        List<SdsAsset> sdsSelectedDocumentAssets = new ArrayList<SdsAsset>();
        List<SdsAsset> sdsDocumentAssets = getSdsDocumentAssets(assetManager, productNumber);
        if (assetIds != null) {
            if (!StringUtils.isEmpty(productNumber)) {
                for (String asset : assetIds) {
                    SdsAsset sdsAsset = sdsDocumentAssets.stream().filter(p -> p.getId().toString().equals(asset)).findFirst().orElse(null);
                    sdsSelectedDocumentAssets.add(sdsAsset);
                }
            }
        }
        return sdsSelectedDocumentAssets;
    }
    public List<Asset> getSelectedSdsDocuments(IngredionAssetManager assetManager, List<String> assetIds, String productNumber) {
       return getSdsDocuments(assetManager, productNumber, assetIds);

    }


   /* public byte[] getOutputStream(List<TechnicalDocumentAsset> technicalDocumentsList,List<SdsAsset> sdsDocumentsList ) {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ZipOutputStream zos = new ZipOutputStream(baos);
        byte bytes[] = new byte[2048];
        try {
            for (TechnicalDocumentAsset techDocsAsset : technicalDocumentsList) {
                InputStream is1 = (InputStream) techDocsAsset.getOriginal().getStream();
                BufferedInputStream bis = new BufferedInputStream(is1);
                ZipEntry entry = new ZipEntry(techDocsAsset.getName());
                zos.putNextEntry(entry);
                techDocsAsset.getOriginal().getStream();
                int bytesRead;
                while ((bytesRead = bis.read(bytes)) != -1) {
                    zos.write(bytes, 0, bytesRead);
                }
                zos.closeEntry();
                bis.close();
                is1.close();
            }
            zos.flush();
            baos.flush();
            zos.close();
            baos.close();
        } catch (IOException e) {
            log.error("exception" + e.getMessage());
        }
        return baos.toByteArray();
    }*/

    public byte[] getOutputStream(List<TechnicalDocumentAsset> technicalDocumentsList, List<SdsAsset> sdsDocumentsList) {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ZipOutputStream zos = new ZipOutputStream(baos);
        byte[] bytes = new byte[2048];
        try {
            if (technicalDocumentsList != null) {
                for (TechnicalDocumentAsset techDocsAsset : technicalDocumentsList) {
                    InputStream is1 = techDocsAsset.getAsset().getOriginal().getStream();
                    BufferedInputStream bis = new BufferedInputStream(is1);
                    ZipEntry entry = new ZipEntry(techDocsAsset.getName());
                    zos.putNextEntry(entry);
                    int bytesRead;
                    while ((bytesRead = bis.read(bytes)) != -1) {
                        zos.write(bytes, 0, bytesRead);
                    }
                    bis.close();
                    is1.close();
                }
            }
            if (sdsDocumentsList != null) {
                for (SdsAsset sdsAsset : sdsDocumentsList) {
                    InputStream is1 = sdsAsset.getAsset().getOriginal().getStream();
                    BufferedInputStream bis = new BufferedInputStream(is1);
                    ZipEntry entry = new ZipEntry(sdsAsset.getName());
                    zos.putNextEntry(entry);
                    int bytesRead;
                    while ((bytesRead = bis.read(bytes)) != -1) {
                        zos.write(bytes, 0, bytesRead);
                    }
                    bis.close();
                    is1.close();
                }
            }
            zos.closeEntry();
            zos.flush();
            baos.flush();
            zos.close();
            baos.close();
        } catch (IOException e) {
            log.error("exception" + e.getMessage());
        }
        return baos.toByteArray();
    }

    public byte[] getOutputStream(List<Asset> technicalDocumentsList) {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ZipOutputStream zos = new ZipOutputStream(baos);
        byte[] bytes = new byte[2048];
        try {
        	String title ="check";
            if (technicalDocumentsList != null) {
                for (Asset techDocsAsset : technicalDocumentsList) {
                    InputStream is1 = techDocsAsset.getOriginal().getStream();
                    BufferedInputStream bis = new BufferedInputStream(is1);
                    
					Resource metadataNode = techDocsAsset.adaptTo(Resource.class); 
                    Resource meta = metadataNode.getChild("jcr:content/metadata");
					if (meta !=null && techDocsAsset.getPath().contains("technical-documents")) {
					title = meta.getValueMap().get("ingredion:title", String.class);
                     if (title == null || title.isEmpty()) 
                        {
                        title = techDocsAsset.getName();
                        } 
                    } 
                    else {
                     title = techDocsAsset.getName(); 
                    }

					ZipEntry entry = new ZipEntry(title);
                    zos.putNextEntry(entry);
                    int bytesRead;
                    while ((bytesRead = bis.read(bytes)) != -1) {
                        zos.write(bytes, 0, bytesRead);
                    }
                    bis.close();
                    is1.close();
                }
            }

            zos.closeEntry();
            zos.flush();
            baos.flush();
            zos.close();
            baos.close();
        } catch (IOException e) {
            log.error("exception" + e.getMessage());
        }
        return baos.toByteArray();
    }


    public String getFileName(ProductSummary product) {
        return product.getName();
    }

    public List<TechnicalDocumentsView> getTechnicalDocumentAssetsViewList(IngredionAssetManager assetManager, Region region, Integer productId) {
        List<TechnicalDocumentsView> technicalDocumentAssetsViewList = new ArrayList<>();
        if (region != null && productId != null) {
            try {
                List<TechnicalDocumentAsset> technicalDocumentAssets = assetManager.getTechnicalDocumentAssets(region, productId).stream()
                        .filter(asset -> asset.getTechnicalDocument().getDocumentType() != null && asset.getTechnicalDocument().getDocumentType().isPublick()).collect(Collectors.toList());
                for (TechnicalDocumentAsset asset : technicalDocumentAssets) {
                    TechnicalDocumentsView technicalDocumentsView = new TechnicalDocumentsView();
                    technicalDocumentsView.setDocumentType(asset.getTechnicalDocument().getDocumentType().getDisplayName());
                    //String oldassetFormat = !StringUtils.isEmpty(asset.getMimeType()) ? MediaType.parse(asset.getMimeType()).subtype().toUpperCase() : "";
                    //log.info("MIME type using old MediaType:{}",oldassetFormat);
                    String assetFormat = MimeUtils.mimeSubType(asset.getMimeType());
                    log.info("MIME type using new util class: {}",assetFormat);
                    technicalDocumentsView.setFormat(assetFormat);
                    technicalDocumentsView.setSize(FileUtils.byteCountToDisplaySize(asset.getAsset().getOriginal().getSize()));
                    //technicalDocumentsView.setPath(asset.getPath());
                    String downloadUrl = "/bin/ingredion-com/viewdownload?path=" + URLEncoder.encode(asset.getPath(),StandardCharsets.UTF_8);
                    technicalDocumentsView.setPath(downloadUrl);
                    technicalDocumentsView.setId(asset.getMetadataValue("ingredion:id"));
                    technicalDocumentsView.setTitle(asset.getMetadataValue("ingredion:title"));
                    technicalDocumentAssetsViewList.add(technicalDocumentsView);
                    Collections.sort(technicalDocumentAssetsViewList, new TechnicalDocumentsViewComparator());
                }
            } catch (Exception e) {
                /*
                 * Do nothing. There is a known issue with DefaultIngredionAssetManager
                 * and how it's handling some poorly imported documents.
                 * 
                 * Surrounding this call with a try/catch to handle IllegalStateExceptions
                 * more gracefully
                */ 
                if (log.isWarnEnabled()) {
                    log.warn(e.getLocalizedMessage(), e);
                }
            }
        }
        return technicalDocumentAssetsViewList;
    }

    public List<SdsDocumentView> getSdsAssetsViewList(IngredionAssetManager assetManager, String productNumber, SdsLocaleService sdsLocaleService) {
        List<SdsDocumentView> sdsAssetsViewList = new ArrayList<>();
        List<SdsLocale> sdsLocaleList = sdsLocaleService.getSdsLocales();
        if (!StringUtils.isEmpty(productNumber)) {
            try {
                List<SdsAsset> sdsAssets = assetManager.getSdsAssets(productNumber);
                for (SdsAsset asset : sdsAssets) {
                    SdsDocumentView sdsDocumentView = new SdsDocumentView();
                    SdsLocale sdsLocale = sdsLocaleList.stream().filter(locale -> locale.getLanguageCode().
                            equalsIgnoreCase(asset.getSds().getLanguageCode())).findAny().orElse(null);
                    
                    if(sdsLocale == null && asset.getSds().getLanguageCode().contains("BRA")) {
                    	
                    	if (asset.getSds().getLanguageCode().equals("BRAEN")) { 					
                    		sdsLocale = new SdsLocale("BRAZIL", "ENGLISH", asset.getSds().getLanguageCode());
                    	}else if (asset.getSds().getLanguageCode().equals("BRAPT")) { 					
                    		sdsLocale = new SdsLocale("BRAZIL", "PORTUGUESE", asset.getSds().getLanguageCode());
						}else if (asset.getSds().getLanguageCode().equals("BRASP")) { 					
                    		sdsLocale = new SdsLocale("BRAZIL", "SPANISH", asset.getSds().getLanguageCode());
						}
                    }        
                    sdsDocumentView.setLocale(sdsLocale);
                    sdsDocumentView.setId(asset.getId().toString());
                    sdsDocumentView.setSize(FileUtils.byteCountToDisplaySize(asset.getAsset().getOriginal().getSize()));
                    sdsDocumentView.setPath(asset.getPath());
                    sdsAssetsViewList.add(sdsDocumentView);
                }
            } catch (Exception e) {
                /*
                 * Do nothing. There is a known issue with DefaultIngredionAssetManager
                 * and how it's handling some poorly imported documents.
                 * 
                 * Surrounding this call with a try/catch to handle IllegalStateExceptions
                 * more gracefully
                */ 
                if (log.isWarnEnabled()) {
                    log.warn(e.getLocalizedMessage(), e);
                }
            }
        }
        return sdsAssetsViewList;
    }
}
