package com.ingredion.core.servlets;

import com.day.cq.dam.api.Asset;
import com.day.cq.search.QueryBuilder;
import com.ingredion.core.helpers.IngredientAssets;
import com.ingredion.core.services.product.ProductManager;
import com.ingredion.core.services.asset.IngredionAssetManager;
import com.ingredion.core.services.taxonomy.models.*;
import com.ingredion.core.services.taxonomy.models.Product;
import com.ingredion.core.util.IngredionConstants;
import org.apache.commons.lang3.StringUtils;
import org.apache.jackrabbit.vault.packaging.JcrPackage;
import org.apache.sling.api.SlingHttpServletRequest;
import org.apache.sling.api.SlingHttpServletResponse;
import org.apache.sling.api.resource.Resource;
import org.apache.sling.api.servlets.HttpConstants;
import org.apache.sling.api.servlets.ServletResolverConstants;
import org.apache.sling.api.servlets.SlingSafeMethodsServlet;
import org.osgi.framework.Constants;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.servlet.Servlet;
import javax.servlet.ServletOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

@Component(service = Servlet.class,
        property = {
            Constants.SERVICE_DESCRIPTION + "=Ingredient Documents Download",
            ServletResolverConstants.SLING_SERVLET_METHODS + IngredionConstants.EQUAL + HttpConstants.METHOD_GET,
            ServletResolverConstants.SLING_SERVLET_PATHS + IngredionConstants.EQUAL + DocumentsDownloadServlet.PATH,
            ServletResolverConstants.SLING_SERVLET_SELECTORS + IngredionConstants.EQUAL + IngredionConstants.DOWNLOAD_SELECTOR,
            ServletResolverConstants.SLING_SERVLET_EXTENSIONS + IngredionConstants.EQUAL + IngredionConstants.ZIP_EXTENSION
        }

)
public class DocumentsDownloadServlet extends SlingSafeMethodsServlet {
    private static final long serialVersionUID = 1L;
    private static final Logger log = LoggerFactory.getLogger(DocumentsDownloadServlet.class);

    public static final String PATH = "/bin/ingredion-com/documents-download";

    @Reference
    private transient ProductManager productPageManager;
    @Reference
    private transient QueryBuilder queryBuilder;


    @Reference
    private transient IngredionAssetManager assetManager;

    private transient ProductSummary productSummary;

    private transient IngredientAssets ingredientAssets = new IngredientAssets();

    @Override
    protected void doGet(final SlingHttpServletRequest req,
                         final SlingHttpServletResponse resp){
        try {
            String[] selectors = req.getRequestPathInfo().getSelectors();
            Region region = null;
            if (selectors.length == 2 && "download".equals(selectors[1])) {
                String regionName = selectors[0];
                region = new Region(regionName,regionName,regionName);
                log.info("Region:{}",region.getName());
            }
            byte[] zip=null;
            String fileName="";
            String productId = req.getParameter("productId");
            log.info("productId:{}",productId);
            String assetsId = req.getParameter("assetId");
            log.info("assetsId:{}",assetsId);
            String documentType=req.getParameter("documentType");
            log.info("documentType:{}",documentType);
            List<String> assetsList = new ArrayList<String>();

            if (!StringUtils.isEmpty(assetsId)) {
                String[] temp = assetsId.split(",");
                for (String s : temp) {
                    assetsList.add(s);
                }
            }
            if (!StringUtils.isEmpty(productId) && Objects.nonNull(region)){
                productSummary = productPageManager.getProduct(Objects.requireNonNull(region.getName()), productId, queryBuilder, req);
                log.info("productSummary:{}",productSummary);
                fileName = ingredientAssets.getFileName(productSummary);
                log.info("fileName:{}",fileName);

            }
            if (productSummary!=null && assetsList.size() == 0 && documentType.equalsIgnoreCase("all")) {
                //download combined list of technical and SDS document
                List<Asset> documentList = new ArrayList<>();
                documentList.addAll( ingredientAssets.getTechnicalDocuments(assetManager, region, Integer.parseInt(productId), assetsList));
                documentList.addAll( ingredientAssets.getSdsDocuments(assetManager, productSummary.getProductNumber(), assetsList));
                zip = ingredientAssets.getOutputStream(documentList);
            } else if(productSummary!=null && assetsList.size()>0 && documentType.equalsIgnoreCase("technical")) {
                // download technical documents
                List<Asset> technicalDocumentAssets = ingredientAssets.getSelectedTechnicalDocuments(assetManager, assetsList, region, Integer.parseInt(productId));
                zip = ingredientAssets.getOutputStream(technicalDocumentAssets);
            }
            else if(productSummary!=null && assetsList.size()>0 && documentType.equalsIgnoreCase("sds")) {
                //download SDS documents
                List<Asset> sdsDocumentAssets = ingredientAssets.getSelectedSdsDocuments(assetManager, assetsList, productSummary.getProductNumber());
                zip = ingredientAssets.getOutputStream(sdsDocumentAssets);
            }
            //ZIP up the AEM DAM Assets

            ServletOutputStream sos = resp.getOutputStream();
            resp.setContentType(JcrPackage.MIME_TYPE);
            resp.setHeader("Content-Disposition", "attachment;filename=" + fileName + ".zip");
            // Write bytes to tmp file.
            if(zip!=null){
                sos.write(zip);
            }
            sos.flush();
        } catch (IOException e) {
            log.error("exception" + e.getMessage());
        }
    }

}
