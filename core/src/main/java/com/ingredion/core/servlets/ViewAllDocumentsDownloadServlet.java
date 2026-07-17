package com.ingredion.core.servlets;

import com.day.cq.dam.api.Asset;
import com.ingredion.core.util.IngredionConstants;

import org.apache.commons.io.IOUtils;
import org.apache.sling.api.SlingHttpServletRequest;
import org.apache.sling.api.SlingHttpServletResponse;
import org.apache.sling.api.resource.Resource;
import org.apache.sling.api.resource.ResourceResolver;
import org.apache.sling.api.servlets.HttpConstants;
import org.apache.sling.api.servlets.ServletResolverConstants;
import org.apache.sling.api.servlets.SlingAllMethodsServlet;
import org.osgi.framework.Constants;
import org.osgi.service.component.annotations.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.servlet.Servlet;
import java.io.InputStream;

@Component(
        service = Servlet.class,
        property = {
                Constants.SERVICE_DESCRIPTION + "=Ingredient View All Document Download Servlet",
                ServletResolverConstants.SLING_SERVLET_METHODS + IngredionConstants.EQUAL + HttpConstants.METHOD_GET,
                ServletResolverConstants.SLING_SERVLET_PATHS + IngredionConstants.EQUAL+ ViewAllDocumentsDownloadServlet.PATH
        }
)
public class ViewAllDocumentsDownloadServlet extends SlingAllMethodsServlet {

    private static final Logger log = LoggerFactory.getLogger(ViewAllDocumentsDownloadServlet.class);
    public static final String PATH = "/bin/ingredion-com/viewdownload";

    @Override
    protected void doGet(final SlingHttpServletRequest req, final SlingHttpServletResponse resp) {
        String assetPath = req.getParameter("path");

        if (assetPath == null || assetPath.isEmpty()) {
            resp.setStatus(SlingHttpServletResponse.SC_BAD_REQUEST);
            log.warn("Missing required parameter: path");
            return;
        }

        try {
            ResourceResolver resolver = req.getResourceResolver();
            Resource assetRes = resolver.getResource(assetPath);

            if (assetRes == null) {
                resp.setStatus(SlingHttpServletResponse.SC_NOT_FOUND);
                log.warn("Asset not found at path: {}", assetPath);
                return;
            }

            Asset asset = assetRes.adaptTo(Asset.class);
            if (asset == null) {
                resp.setStatus(SlingHttpServletResponse.SC_NOT_FOUND);
                log.warn("Resource is not a valid DAM asset: {}", assetPath);
                return;
            }

            // Get original rendition
            try (InputStream is = asset.getOriginal().getStream()) {
                String downloadName = asset.getMetadataValue("ingredion:title");
                if (downloadName == null || downloadName.isEmpty()) {
                    downloadName = asset.getName();
                }

                // Set headers
                resp.setContentType(asset.getMimeType());
                resp.setHeader("Content-Disposition", "attachment; filename=\"" + downloadName + "\"");

                IOUtils.copy(is, resp.getOutputStream());
            }
        } catch (Exception e) {
            log.error("Error streaming asset from path: {}", assetPath, e);
            resp.setStatus(SlingHttpServletResponse.SC_INTERNAL_SERVER_ERROR);
        }
    }
}
