package com.pointbluetech.ig.collector.saphana.rfc;

import com.netiq.daas.common.CommonImpl;
import com.netiq.daas.common.DaaSException;
import org.codehaus.jettison.json.JSONObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Properties;

public class RfcServiceParams {

    static final Logger LOGGER = LoggerFactory.getLogger(RfcServiceParams.class.getName());

    private static final String CONNECTION_TYPE_PARAM = "connection_type";
    private static final String APP_SERVER_PARAM = "app-server";
    private static final String SERVER_PARAM = "server";
    private static final String MSG_SERVER_PARAM = "msg-server";
    private static final String INSTANCE_PARAM = "instance";
    private static final String SYSTEM_ID_PARAM = "system-id";
    private static final String LOGON_GROUP_PARAM = "logon-group";
    private static final String CLIENT_PARAM = "client";
    private static final String LANG_PARAM = "language-code";
    private static final String PAGE_SIZE_LIMIT = "page-size-limit";
    private static final String SEARCH_CLASS = "search-class";
    private static final String USE_SNC_PARAM = "use_snc";
    private static final String SNC_LIBRARY_PARAM = "snc-library";
    private static final String SNC_MYNAME_PARAM = "snc-myname";
    private static final String SNC_PARTNER_NAME_PARAM = "snc-partner-name";
    private static final String SNC_QOP_PARAM = "snc-qop";
    private static final String ASSIGNMENT_MODE_PARAM = "assignment-mode";

    private String connectionType;
    private String appServer;
    private String msgServer;
    private int instanceNumber;
    private String systemId;
    private String logonGroup;
    private int client;
    private String language;
    private int pageSizeLimit;
    private String searchClass;
    private boolean useSNC;
    private String sncLibrary;
    private String sncMyName;
    private String sncPartnerName;
    private int sncQop;
    private int assignmentMode;

    public RfcServiceParams(JSONObject jsonRequest) throws DaaSException {
        LOGGER.debug("RfcServiceParams: " + jsonRequest.toString());

        // search-class comes from view-parms at collection time, not from service-parms
        this.searchClass = CommonImpl.getServiceParamString(jsonRequest, SEARCH_CLASS, null);
        LOGGER.debug("searchClass: " + searchClass);

        this.client = CommonImpl.validateServiceParamInt(jsonRequest, CLIENT_PARAM).intValue();
        LOGGER.debug("client: " + client);

        this.language = CommonImpl.validateServiceParamString(jsonRequest, LANG_PARAM);
        LOGGER.debug("language: " + language);

        this.connectionType = CommonImpl.getServiceParamString(jsonRequest, CONNECTION_TYPE_PARAM, "APPServer");
        LOGGER.debug("connectionType: " + connectionType);

        if (isMessageServerConnection()) {
            this.msgServer = CommonImpl.validateServiceParamString(jsonRequest, MSG_SERVER_PARAM);
            this.systemId = CommonImpl.validateServiceParamString(jsonRequest, SYSTEM_ID_PARAM);
            this.logonGroup = CommonImpl.validateServiceParamString(jsonRequest, LOGON_GROUP_PARAM);
            LOGGER.debug("msgServer: " + msgServer + ", systemId: " + systemId + ", logonGroup: " + logonGroup);
        } else {
            // Application server (direct) connection
            String server = CommonImpl.getServiceParamString(jsonRequest, APP_SERVER_PARAM, null);
            if (server == null || server.isEmpty()) {
                server = CommonImpl.validateServiceParamString(jsonRequest, SERVER_PARAM);
            }
            this.appServer = server;
            this.instanceNumber = CommonImpl.validateServiceParamInt(jsonRequest, INSTANCE_PARAM).intValue();
            LOGGER.debug("appServer: " + appServer + ", instance: " + instanceNumber);
        }

        this.pageSizeLimit = CommonImpl.getServiceParamInt(jsonRequest, PAGE_SIZE_LIMIT, 500);
        LOGGER.debug("pageSizeLimit: " + pageSizeLimit);

        // SNC settings
        int sncFlag = CommonImpl.getServiceParamInt(jsonRequest, USE_SNC_PARAM, 0);
        this.useSNC = sncFlag == 1;
        if (useSNC) {
            this.sncMyName = CommonImpl.validateServiceParamString(jsonRequest, SNC_MYNAME_PARAM);
            this.sncLibrary = CommonImpl.validateServiceParamString(jsonRequest, SNC_LIBRARY_PARAM);
            this.sncPartnerName = CommonImpl.validateServiceParamString(jsonRequest, SNC_PARTNER_NAME_PARAM);
            this.sncQop = CommonImpl.validateServiceParamInt(jsonRequest, SNC_QOP_PARAM).intValue();
        }

        // Assignment collection mode: 0 = rfc_read_table (default), 1 = bapi_per_user
        this.assignmentMode = CommonImpl.getServiceParamInt(jsonRequest, ASSIGNMENT_MODE_PARAM, 0);
        LOGGER.debug("assignmentMode: " + assignmentMode);
    }

    public boolean isMessageServerConnection() {
        return "MSGServer".equals(connectionType);
    }

    /**
     * Build JCo connection properties from the parsed parameters.
     */
    public Properties buildJCoProperties(String user, String password) {
        Properties props = new Properties();

        if (isMessageServerConnection()) {
            props.setProperty("jco.client.mshost", msgServer);
            props.setProperty("jco.client.r3name", systemId);
            props.setProperty("jco.client.group", logonGroup);
        } else {
            props.setProperty("jco.client.ashost", appServer);
            props.setProperty("jco.client.sysnr", Integer.toString(instanceNumber));
        }

        props.setProperty("jco.client.client", Integer.toString(client));
        props.setProperty("jco.client.user", user);
        props.setProperty("jco.client.passwd", password);
        props.setProperty("jco.client.lang", language.toUpperCase());
        props.setProperty("jco.destination.pool_capacity", "1");
        props.setProperty("jco.destination.peak_limit", "0");

        if (useSNC) {
            props.setProperty("jco.client.snc_mode", "1");
            props.setProperty("jco.client.snc_myname", sncMyName);
            props.setProperty("jco.client.snc_lib", sncLibrary);
            props.setProperty("jco.client.snc_partnername", sncPartnerName);
            props.setProperty("jco.client.snc_qop", Integer.toString(sncQop));
        }

        return props;
    }

    public String getSearchClass() { return searchClass; }
    public int getPageSizeLimit() { return pageSizeLimit; }
    public String getLanguage() { return language; }
    public int getAssignmentMode() { return assignmentMode; }
    public int getClient() { return client; }
}
