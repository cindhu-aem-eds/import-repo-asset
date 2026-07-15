package com.ingredion.core.servlets;

import com.ingredion.core.services.asset.IngredionAssetManager;
import com.ingredion.core.services.taxonomy.models.Product;
import com.ingredion.core.services.taxonomy.models.Region;
import com.ingredion.core.services.taxonomy.models.TechnicalDocument;
import com.ingredion.core.services.taxonomy.models.TechnicalDocumentAsset;
import com.ingredion.core.services.traits.RegionServletTrait;
import com.ingredion.core.util.IngredionConstants;
import org.apache.sling.api.SlingHttpServletRequest;
import org.apache.sling.api.SlingHttpServletResponse;
import org.apache.sling.api.servlets.HttpConstants;
import org.apache.sling.api.servlets.ServletResolverConstants;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import javax.servlet.Servlet;
import javax.servlet.ServletException;
import java.io.IOException;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Servlet that handles HTTP GET requests at /bin/importer/technical-documents.
 * Returns a JSON object containing an array of technical document assets for the specified region.
 * The region is determined via request parameters.
 * Example request:
 *   <a href="http://localhost:4502/bin/importer/technical-documents?regionName=na&regionTitle=North%20America">...</a>
 * Parameters:
 *   regionName - The identifier of the region.
 *   regionTitle - The display title of the region.
 *
 */
@Component(
        service = Servlet.class,
        property = {
                ServletResolverConstants.SLING_SERVLET_PATHS + IngredionConstants.EQUAL + ImporterTechnicalDocumentsServlet.PATH,
                ServletResolverConstants.SLING_SERVLET_METHODS + IngredionConstants.EQUAL + HttpConstants.METHOD_GET
        }
)
public class ImporterTechnicalDocumentsServlet extends AbstractJsonResponseServlet implements RegionServletTrait {
    private static final Logger LOG = LoggerFactory.getLogger(ImporterTechnicalDocumentsServlet.class);

    public static final String PATH = "/bin/importer/technical-documents";
    @Reference
    private IngredionAssetManager assetManager;

    @Override
    protected void doGet(SlingHttpServletRequest request, SlingHttpServletResponse response) throws IOException {
        Region region = getRegion(request);


        List<TechnicalDocumentAsset> technicalDocuments = assetManager.getTechnicalDocumentAssets(region);
        List<Map<String, Object>> data;
        data = technicalDocuments.stream()
                .sorted(Comparator.comparing(
                        tda -> {
                            TechnicalDocument td = tda.getTechnicalDocument();
                            return td != null ? td.getTitle() : null;
                        },
                        Comparator.nullsFirst(String::compareToIgnoreCase)
                ))
                .map(technicalDocument -> {
                    Map<String, Object> map = new HashMap<>();
                    map.put("id", technicalDocument.getId());
                    map.put("title", technicalDocument.getTechnicalDocument() != null ? technicalDocument.getTechnicalDocument().getTitle() : null);
                    map.put("path", technicalDocument.getPath());
                    map.put("documentType", technicalDocument.getTechnicalDocument() != null &&
                            technicalDocument.getTechnicalDocument().getDocumentType() != null
                            ? technicalDocument.getTechnicalDocument().getDocumentType().getTitle()
                            : "");
<<<<<<< HEAD
                    LOG.info("technicalDocument.getTechnicalDocument() not null :{}", technicalDocument.getTechnicalDocument());
                    LOG.info("technicalDocument.getTechnicalDocument().getDocumentType() : {}",technicalDocument.getTechnicalDocument().getDocumentType());
                    LOG.info("technicalDocument.getTechnicalDocument().getDocumentType().getTitle() :{}",technicalDocument.getTechnicalDocument().getDocumentType().getTitle());
                    LOG.info("technicalDocument.getTechnicalDocument().getDocumentType().getDisplayName() :{}",technicalDocument.getTechnicalDocument().getDocumentType().getDisplayName());
=======

                LOG.info(" value of technicalDocument.getTechnicalDocument(): {}",technicalDocument.getTechnicalDocument());
                LOG.info(" value of technicalDocument.getDocumentType(): {}",technicalDocument.getTechnicalDocument().getDocumentType());
                LOG.info(" value of technicalDocument.getDocumentType().getDisplayName(): {}",technicalDocument.getTechnicalDocument().getDocumentType().getDisplayName());
                LOG.info(" value of technicalDocument.getDocumentType().getTitle(): {}",technicalDocument.getTechnicalDocument().getDocumentType().getTitle());

                    /* map.put("documentTypeTesting", technicalDocument.getTechnicalDocument() != null &&
                            technicalDocument.getTechnicalDocument().getDocumentType() != null
                            ? technicalDocument.getTechnicalDocument().getDocumentType().getDisplayName()
                            : "");     */
                                
>>>>>>> 53ba64585ee54b387866c7dab0f7b889abd38df4
                    map.put("products", technicalDocument.getTechnicalDocument() != null
                            ? technicalDocument.getTechnicalDocument().getProducts().stream()
                            .map(Product::getTitle)
                            .collect(Collectors.joining("<br>"))
                            : "");
                    return map;
                })
                .collect(Collectors.toList());

        Map<String, Object> result = Collections.singletonMap("data", data);
        try {
            writeJsonResponse(response, result);
        } catch (ServletException e) {
            LOG.error("Exception while fetching technical documents",e);
        }
    }
}
