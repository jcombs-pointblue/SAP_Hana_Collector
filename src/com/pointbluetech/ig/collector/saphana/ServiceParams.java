package com.pointbluetech.ig.collector.saphana;

import com.netiq.daas.common.CommonImpl;
import com.netiq.daas.common.DaaSException;
import org.codehaus.jettison.json.JSONObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class ServiceParams {

    private static final String HOST_PARAM = "server";
    private static final String PORT_PARAM = "port";
    private static final String DATABASE_NAME_PARAM = "database-name";
    private static final String USE_SSL_PARAM = "use-ssl";
    private static final String TRUST_ALL_CERTS_PARAM = "trust-all-certs";
    private static final String CERTIFICATE_PARAM = "security-certificate";
    private static final String PAGE_SIZE_LIMIT = "page-size-limit";
    private static final String SEARCH_CLASS = "search-class";
    private static final String READ_TIMEOUT = "read-timeout-secs";

    static final Logger LOGGER = LoggerFactory.getLogger(ServiceParams.class.getName());

    private String host;
    private int port;
    private String databaseName;
    private boolean useSsl;
    private boolean trustAllCerts;
    private String serverCertificate;
    private int pageSizeLimit;
    private String searchClass;
    private int readTimeout;

    public ServiceParams(JSONObject jsonRequest) throws DaaSException {
        LOGGER.debug("Service Params: " + jsonRequest.toString());

        // search-class comes from view-parms at collection time, not from service-parms
        this.searchClass = CommonImpl.getServiceParamString(jsonRequest, SEARCH_CLASS, null);
        LOGGER.debug("searchClass: " + searchClass);

        this.host = CommonImpl.validateServiceParamString(jsonRequest, HOST_PARAM);
        LOGGER.debug("host: " + host);

        this.port = CommonImpl.validateServiceParamInt(jsonRequest, PORT_PARAM).intValue();
        LOGGER.debug("port: " + port);

        this.databaseName = CommonImpl.getServiceParamString(jsonRequest, DATABASE_NAME_PARAM, null);
        LOGGER.debug("databaseName: " + databaseName);

        this.useSsl = CommonImpl.getServiceParamBoolean(jsonRequest, USE_SSL_PARAM, true);
        LOGGER.debug("useSsl: " + useSsl);

        this.trustAllCerts = CommonImpl.getServiceParamBoolean(jsonRequest, TRUST_ALL_CERTS_PARAM, false);
        LOGGER.debug("trustAllCerts: " + trustAllCerts);

        this.serverCertificate = CommonImpl.getServiceParamString(jsonRequest, CERTIFICATE_PARAM, null);
        LOGGER.debug("serverCertificate: " + (serverCertificate != null ? "[provided]" : "null"));

        this.pageSizeLimit = CommonImpl.getServiceParamInt(jsonRequest, PAGE_SIZE_LIMIT, 500);
        LOGGER.debug("pageSizeLimit: " + pageSizeLimit);

        this.readTimeout = CommonImpl.getServiceParamInt(jsonRequest, READ_TIMEOUT, 600);
        LOGGER.debug("readTimeout: " + readTimeout);
    }

    public String getHost() {
        return host;
    }

    public int getPort() {
        return port;
    }

    public String getDatabaseName() {
        return databaseName;
    }

    public boolean isUseSsl() {
        return useSsl;
    }

    public boolean isTrustAllCerts() {
        return trustAllCerts;
    }

    public String getServerCertificate() {
        return serverCertificate;
    }

    public int getPageSizeLimit() {
        return pageSizeLimit;
    }

    public String getSearchClass() {
        return searchClass;
    }

    public int getReadTimeout() {
        return readTimeout;
    }
}
