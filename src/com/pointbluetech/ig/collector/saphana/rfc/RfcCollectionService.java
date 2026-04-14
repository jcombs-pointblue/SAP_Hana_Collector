package com.pointbluetech.ig.collector.saphana.rfc;

import com.netiq.daas.api.IDaaSService;
import com.netiq.daas.api.IDataSourceService;
import com.netiq.daas.common.CommonImpl;
import com.netiq.daas.common.DaaSException;
import com.netiq.daas.common.UUID;
import org.codehaus.jettison.json.JSONArray;
import org.codehaus.jettison.json.JSONException;
import org.codehaus.jettison.json.JSONObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * DaaS CollectionService for SAP ABAP-layer user/role collection via RFC.
 * <p>
 * Uses SAP JCo (Java Connector) to communicate with SAP systems via RFC protocol.
 * Supports both Application Server (direct) and Message Server (load-balanced) connections.
 */
public class RfcCollectionService implements IDaaSService, IDataSourceService {

    static final Logger LOGGER = LoggerFactory.getLogger(RfcCollectionService.class.getName());
    private static final Map<String, RfcCollector> g_collections = new ConcurrentHashMap<>();
    private boolean m_cancel = false;

    private RfcCollector m_collector = null;
    private RfcServiceParams serviceParams = null;

    @Override
    public void shutdown() {
        LOGGER.debug("In shutdown...");
        if (m_collector != null) {
            m_collector.shutdown();
        }
    }

    @Override
    public void setConfigData(String traceFileName, int traceLevel, String instanceID, JSONObject configData) throws DaaSException {
        try {
            LOGGER.info("Setting config data for SAPRFCCollector version 1.0.0");
            serviceParams = new RfcServiceParams(configData);
        } catch (Exception thr) {
            throw new DaaSException(thr, CommonImpl.TYPE_INVALID_PARAMETER);
        }
    }

    @Override
    public void serviceTest(String s) throws DaaSException {
        LOGGER.debug("In serviceTest...");
        m_collector = new RfcCollector(serviceParams);
        setConnectorCredentials(s);
        LOGGER.debug("serviceTest set Credentials successful");
        m_collector.testConnection();
    }

    @Override
    public void viewTest(JSONObject jsonObject) throws DaaSException {
        LOGGER.debug("In viewTest...");
        JSONObject resObj = executeJSONChunkRequest(jsonObject, null, 1);
        try {
            JSONArray results = resObj.getJSONArray("Results");
            if (results.length() > 0) {
                LOGGER.debug("View Test successful");
            } else {
                throw new DaaSException("View Test failed", CommonImpl.DAAS_ERROR_CONNECTION_FAILURE);
            }
        } catch (JSONException je) {
            throw new DaaSException(je, CommonImpl.TYPE_DAAS_GENERAL);
        }
    }

    @Override
    public JSONObject executeJSONRequest(String type, JSONObject jsonRequest) throws DaaSException {
        throw new DaaSException("executeJSONRequest not implemented", CommonImpl.TYPE_INVALID_REQUEST);
    }

    @Override
    public JSONObject executeJSONChunkRequest(JSONObject jsonRequest, String token, int chunkSize) throws DaaSException {
        String newToken = token;

        if (LOGGER.isDebugEnabled()) {
            try {
                JSONObject sanitized = new JSONObject(jsonRequest.toString());
                sanitized.remove(CommonImpl.DAAS_AUTH_ATTR);
                LOGGER.debug(sanitized.toString(2));
            } catch (JSONException je) {
                LOGGER.debug("Unable to log request");
            }
        }

        try {
            LOGGER.trace("In executeJSONChunkRequest...");
            if (newToken == null) {
                newToken = UUID.generate().toString();

                LOGGER.debug("searchClass: " + serviceParams.getSearchClass());

                m_collector = new RfcCollector(serviceParams);
                m_collector.setCollectionPageSize(chunkSize);

                if (jsonRequest.has(CommonImpl.DAAS_AUTH_ATTR)) {
                    LOGGER.debug("Setting credentials");
                    String authInfo = jsonRequest.getString(CommonImpl.DAAS_AUTH_ATTR);
                    setConnectorCredentials(authInfo);
                }
                g_collections.put(newToken, m_collector);

            } else {
                m_collector = g_collections.get(token);

                if (jsonRequest.has(CommonImpl.CANCEL)) {
                    m_cancel = jsonRequest.optBoolean(CommonImpl.CANCEL);
                }
            }

            JSONObject resObj = new JSONObject();
            resObj.put(CommonImpl.STATUS, CommonImpl.STATUS_SUCCESS);
            resObj.put(CommonImpl.STATUS_TEXT, CommonImpl.STATUS_SUCCESS);

            if (m_cancel) {
                m_collector = null;
                g_collections.remove(newToken);
                return resObj;
            }

            JSONArray results = m_collector.getChunkResults(jsonRequest);

            int count = results.length();
            resObj.put(CommonImpl.STATUS_TEXT, "RESULT COUNT: " + count);
            resObj.put(CommonImpl.SIZE, count);

            if (m_collector.hasMore()) {
                resObj.put(CommonImpl.MORE_TOKEN, newToken);
                g_collections.put(newToken, m_collector);
            } else {
                LOGGER.debug("All results obtained. Release Collector");
                g_collections.remove(newToken);
            }

            resObj.put(CommonImpl.RESULTS, results);
            return resObj;

        } catch (JSONException je) {
            throw new DaaSException("COMMAND_ERROR: " + je.getLocalizedMessage());
        }
    }

    private void setConnectorCredentials(String authInfo) {
        if (authInfo == null || authInfo.isEmpty()) {
            return;
        }
        String user = authInfo.substring(0, authInfo.indexOf(':'));
        String password = authInfo.substring(authInfo.indexOf(':') + 1);
        m_collector.setCredentials(user, password);
    }
}
