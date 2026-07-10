package com.ingredion.core.services.asset.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.ingredion.core.services.asset.AssetUploadException;
import com.ingredion.core.services.asset.AssetUploadService;
import com.ingredion.core.services.sds.services.SdsDatabaseService;
import com.ingredion.core.services.sharepoint.IngredionSharePointService;
import org.apache.commons.io.IOUtils;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.bouncycastle.openssl.PEMKeyPair;
import org.bouncycastle.openssl.PEMParser;
import org.bouncycastle.openssl.jcajce.JcaPEMKeyConverter;
import org.apache.http.*;
import org.apache.http.client.HttpClient;
import org.apache.http.client.entity.UrlEncodedFormEntity;
import org.apache.http.client.fluent.Form;
import org.apache.http.client.fluent.Request;
import org.apache.http.client.methods.HttpPost;
import org.apache.http.impl.client.HttpClientBuilder;
import org.apache.http.message.BasicNameValuePair;
import org.apache.http.util.EntityUtils;
import org.apache.sling.api.resource.ResourceResolverFactory;
import org.apache.sling.event.jobs.JobManager;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Deactivate;
import org.osgi.service.component.annotations.Reference;
import org.osgi.service.metatype.annotations.Designate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.*;
import java.security.KeyPair;
import java.security.Security;
import java.security.interfaces.RSAPrivateKey;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

@Component(service = AssetUploadService.class, immediate = true)
@Designate(ocd = AssetUploadJobConfig.class)
public class AssetUploadServiceImpl implements AssetUploadService {

    private static final Logger log = LoggerFactory.getLogger(AssetUploadServiceImpl.class);
    private String mimeType = "application/pdf";
    private String aemCsHost;
    private String imsEndpoint;
    private String metascopes;
    private String clientId;
    private String clientSecret;
    private String techAcctId;
    private String imsOrgId;
    private String privateKeyValue;
    private String accessToken;
    private Long expirationTime;
    private int expirationHrs;


    @Reference
    private ResourceResolverFactory resourceResolverFactory;
    @Reference
    private IngredionSharePointService sharePointService;
    @Reference
    private SdsDatabaseService databaseService;
    public static final String TOPIC = "com/ingredion/metadata";

    @Reference
    private JobManager jobManager;

    @Activate
    public void activate(AssetUploadJobConfig config) {
        this.aemCsHost = config.aem_cs_host();
        this.clientId = config.client_id();
        this.clientSecret = config.client_secret();
        this.privateKeyValue = config.private_key();
        this.metascopes = config.metascopes();
        this.techAcctId = config.tech_account_id();
        this.imsOrgId = config.org_id();
        this.imsEndpoint = config.ims_endpoint();
        this.expirationHrs = config.expiration_hrs();
        long now = System.currentTimeMillis();
        this.expirationTime = now + TimeUnit.HOURS.toMillis(expirationHrs);
        this.accessToken = getAccessToken();
    }

    @Deactivate
    public void deactivate() {
        // No ResourceResolver to close
    }

    @Override
    public Integer uploadAssetToCloud(String assetPath, String fileName, String url, Integer sdsId, String importOption, Map<String, Object> properties) throws AssetUploadException {
        // Validate required parameters first
        if (assetPath == null || assetPath.isEmpty()) {
            throw new AssetUploadException("Asset path is required");
        }
        
        if (fileName == null || fileName.isEmpty()) {
            throw new AssetUploadException("File name is required");
        }
        
        if (properties == null || properties.isEmpty()) {
            throw new AssetUploadException("Asset properties are required");
        }
        
        try {
            int lastSlashIndex = assetPath.lastIndexOf('/');
            String assetFolderPath = assetPath.substring(0, lastSlashIndex);
            InputStream inputStream = null;
            // Get the input stream based on the import option
            if ("technicalDocuments".equals(importOption) || "sdsShare".equals(importOption)) {
            	log.info("Import Options:{}", importOption);
                if (url == null || url.isEmpty()) {
                    throw new AssetUploadException("URL is required for technical documents");
                }
                log.info("Getting technical document from URL: {}", url);
                inputStream = sharePointService.getTechnicalDocument(url);
                log.info("inputStream: {}", inputStream);
                if (inputStream == null) {
                    log.info("Failed to get technical document from URL: {}", url);
                    return 400;
                }
            } else if (sdsId != null && sdsId != -1) {
                if (url == null || url.isEmpty()) {
                    throw new AssetUploadException("URL is required even when using SDS ID");
                }
                log.info("Getting SDS document with ID: {}", sdsId);
                inputStream = databaseService.getSdsDocument(sdsId);
                if (inputStream == null) {
                    log.info("Failed to get SDS document with ID: {}", sdsId);
                    return 400;
                }
            } else {
                throw new AssetUploadException("Invalid import option or missing required parameters");
            }
            
            String initiateUploadUrl = this.aemCsHost + assetFolderPath + ".initiateUpload.json";

            // Get asset bytes from InputStream
            byte[] fileBytes = inputStream.readAllBytes();

            log.info("Uploading file @ {}/{} of size {} {}", assetFolderPath, fileName, fileBytes.length, fileBytes.length);
            // Initiate upload
            log.info("fileName in upload asset to cloud : {}", fileName);
            String initiateUploadResponse = initiateUpload(initiateUploadUrl, fileName, fileBytes.length);
            ObjectMapper mapper = new ObjectMapper();
            JsonNode uploadResponse = mapper.readTree(initiateUploadResponse);
            JsonNode filesJSON = uploadResponse.get("files");
            JsonNode fileJSON = filesJSON.get(0);
            log.info("fileJSON: {}", fileJSON.toString());
            log.info("uploadResponse: {}", uploadResponse.toString());

            // Upload binary
            uploadBinary(fileJSON, fileBytes);
            inputStream.close();
            // Complete upload
            Integer completeResponse = completeUpload(this.aemCsHost, uploadResponse, fileName, mimeType);

            log.info("Complete Upload response code is: {} for asset at: {}", completeResponse, assetPath);

            return completeResponse;
        } catch (AssetUploadException e) {
            // Just throw the exception without logging, as it will be logged by the caller
            throw e;
        } catch (IOException e) {
            // Create and throw a new exception without logging
            throw new AssetUploadException("I/O error during asset upload", e);
        } catch (IllegalArgumentException e) {
            throw new AssetUploadException("Invalid argument error uploading asset to cloud", e);
        } catch (SecurityException e) {
            throw new AssetUploadException("Security error uploading asset to cloud", e);
        } catch (RuntimeException e) {
            throw new AssetUploadException("Runtime error uploading asset to cloud", e);
        } catch (Exception e) {
            // Fallback for any other exceptions
            throw new AssetUploadException("Unexpected error uploading asset to cloud", e);
        }
    }
    private String initiateUpload(String initiateUploadUrl, String fileName, int fileLength) throws AssetUploadException {
        try {
            Form form = Form.form()
                    .add("fileName", fileName)
                    .add("fileSize", String.valueOf(fileLength));
            if(isTokenExpired()){
                long now = System.currentTimeMillis();
                this.expirationTime = now + TimeUnit.HOURS.toMillis(this.expirationHrs);
                accessToken = getAccessToken();
            }
            String response = Request.Post(initiateUploadUrl)
                    .addHeader("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                    .addHeader("Authorization", "Bearer " + accessToken)
                    .bodyForm(form.build())
                    .execute().returnContent().asString();
            log.info("Initiate upload response: {}", response);
            return response;
        } catch (IOException | IllegalArgumentException | IllegalStateException e) {
            throw new AssetUploadException("Failed to initiate upload: " + e.getMessage(), e);
        }
    }

    private void uploadBinary(JsonNode fileJSON, byte[] fileBytes) throws AssetUploadException {
        try {
            String binaryPUTUrl = fileJSON.get("uploadURIs").get(0).asText();
            HttpResponse putResponse = Request.Put(binaryPUTUrl)
                    .bodyByteArray(fileBytes)
                    .execute().returnResponse();
            int statusCode = putResponse.getStatusLine().getStatusCode();
            log.info("Blob store upload response code: {}", statusCode);
            if (statusCode < 200 || statusCode > 210) {
                throw new AssetUploadException("Error uploading the binary: Received HTTP " + statusCode);
            }
            log.info("Binary uploaded successfully to blob storage.");
        } catch (AssetUploadException e) {
            throw e;
        } catch (IOException | IllegalArgumentException | IllegalStateException e) {
            throw new AssetUploadException("Failed to upload binary: " + e.getMessage(), e);
        }
    }

    private Integer completeUpload(String aemCsHost, JsonNode uploadResponse, String fileName, String mimeType) throws AssetUploadException {
        try {
            JsonNode filesJSON = uploadResponse.get("files");
            JsonNode fileJSON = filesJSON.get(0);
            String uploadToken = fileJSON.get("uploadToken").asText();
            String completeURI = aemCsHost + uploadResponse.get("completeURI").asText();
            Form form = Form.form()
                    .add("uploadToken", uploadToken)
                    .add("fileName", fileName)
                    .add("mimeType", mimeType);
            Integer response = Request.Post(completeURI)
                    .addHeader("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                    .bodyForm(form.build())
                    .execute().returnResponse().getStatusLine().getStatusCode();
            log.info("Complete upload response code: {}", response);
            return response;
        } catch (IOException | IllegalArgumentException | IllegalStateException e) {
            throw new AssetUploadException("Failed to complete upload: " + e.getMessage(), e);
        }
    }

    public String getAccessToken() {

        String jwtToken = getJWTToken();
        log.info("Getting Access Token");

        try {
            HttpClient httpClient = HttpClientBuilder.create().build();
            HttpHost authServer = new HttpHost(this.imsEndpoint, 443, "https");
            HttpPost authPostRequest = new HttpPost("/ims/exchange/jwt");
            List<NameValuePair> nameValuePairs = new ArrayList< NameValuePair >();
            nameValuePairs.add(new BasicNameValuePair("jwt_token", jwtToken));
            nameValuePairs.add(new BasicNameValuePair("client_id", this.clientId));
            nameValuePairs.add(new BasicNameValuePair("client_secret", this.clientSecret));
            authPostRequest.setEntity(new UrlEncodedFormEntity(nameValuePairs, Consts.UTF_8));
            HttpResponse response;
            response = httpClient.execute(authServer, authPostRequest);
            StatusLine statusLine = response.getStatusLine();
            log.info("The status code is " + statusLine.getStatusCode());
            HttpEntity result = response.getEntity();
            String jsonResponseStr = EntityUtils.toString(result);
            log.info(jsonResponseStr);
            //JsonReader jsonReader = new JsonReader(new StringReader(jsonResponseStr));
            JsonObject jsonObject = JsonParser.parseString(jsonResponseStr).getAsJsonObject();

            log.info("Returning access_token " + jsonObject.get("access_token").getAsString());
            return jsonObject.get("access_token").getAsString();

        } catch (Exception e) {
            log.info("Error: " + e.getMessage());
        }
        return "null";

    }
    public String getJWTToken()
    {
        Security.addProvider(new BouncyCastleProvider());
        RSAPrivateKey privateKey = null;
        try {
            SignatureAlgorithm sa = SignatureAlgorithm.RS256;
            Reader targetReader = new StringReader(privateKeyValue);
            PEMParser pemParser = new PEMParser(targetReader);
            Object object = pemParser.readObject();
            JcaPEMKeyConverter converter = new JcaPEMKeyConverter().setProvider("BC");
            KeyPair kp = converter.getKeyPair((PEMKeyPair) object);
            privateKey = (RSAPrivateKey) kp.getPrivate();

            Map < String, Object > jwtClaims = new HashMap< String, Object >();
            jwtClaims.put("iss", this.imsOrgId);
            jwtClaims.put("sub", this.techAcctId);
            jwtClaims.put("exp", this.expirationTime);
            jwtClaims.put("aud", "https://" + this.imsEndpoint + "/c/" + this.clientId);
            String metascopes[] = new String[] { this.metascopes };
            for (String metascope: metascopes)
            {
                jwtClaims.put("https://" + this.imsEndpoint + "/s/" + metascope, Boolean.TRUE);
            }
            String jwtToken = Jwts.builder().setClaims(jwtClaims).signWith(sa, privateKey).compact();
            log.info("Got JWT Token " + jwtToken);
            pemParser.close();
            return jwtToken;
        } catch (IOException e) {
            log.info("The error is " + e.getMessage());
        }
        return null;
    }
    private boolean isTokenExpired() {
        long now = System.currentTimeMillis();
        return now >= this.expirationTime;
    }
}
