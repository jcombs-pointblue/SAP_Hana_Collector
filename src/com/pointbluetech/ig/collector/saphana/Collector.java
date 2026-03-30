package com.pointbluetech.ig.collector.saphana;

import com.netiq.daas.common.CommonImpl;
import com.netiq.daas.common.DaaSException;
import org.codehaus.jettison.json.JSONArray;
import org.codehaus.jettison.json.JSONException;
import org.codehaus.jettison.json.JSONObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;

public class Collector {

    static final Logger LOGGER = LoggerFactory.getLogger(Collector.class.getName());

    private ServiceParams m_serviceParams;
    private int m_pageSize = 500;
    private int m_offset = 0;
    private boolean m_hasMore = false;

    private String m_user;
    private String m_password;

    private JSONArray m_cachedResults;

    public Collector(ServiceParams params) {
        m_serviceParams = params;
        if (params.getPageSizeLimit() > 0) {
            m_pageSize = params.getPageSizeLimit();
        }
    }

    public void shutdown() {
        LOGGER.debug("Collector shutdown");
        m_cachedResults = null;
    }

    public void testConnection() throws DaaSException {
        if (m_user == null || m_password == null) {
            throw new DaaSException("Credentials not set", CommonImpl.TYPE_INVALID_PARAMETER);
        }
        HanaConnection.testConnection(m_serviceParams, m_user, m_password);
    }

    public void setCollectionPageSize(int pageSize) throws DaaSException {
        if (pageSize < 0) {
            throw new DaaSException("INVALID_PAGE_SIZE: " + pageSize, CommonImpl.TYPE_INVALID_REQUEST, CommonImpl.STATUS_ERROR);
        }
        if (pageSize > 0) {
            m_pageSize = pageSize;
        }
    }

    public JSONArray getChunkResults(JSONObject jsonRequest) throws DaaSException {
        if (m_cachedResults == null) {
            fetchAllResults();
        }
        return getNextPage();
    }

    public boolean hasMore() {
        return m_hasMore;
    }

    public void setCredentials(String user, String password) {
        LOGGER.debug("Setting credentials");
        m_user = user;
        m_password = password;
    }

    private void fetchAllResults() throws DaaSException {
        String searchClass = m_serviceParams.getSearchClass();
        LOGGER.debug("Fetching all results for search-class: " + searchClass);

        Connection conn = null;
        try {
            conn = HanaConnection.getConnection(m_serviceParams, m_user, m_password);

            switch (searchClass) {
                case "Account":
                    AccountCollector accountCollector = new AccountCollector();
                    m_cachedResults = accountCollector.collect(conn);
                    break;
                case "Permission":
                    PermissionCollector permCollector = new PermissionCollector();
                    m_cachedResults = permCollector.collectPermissions(conn);
                    break;
                case "PermissionToHolder":
                    PermissionCollector pthCollector = new PermissionCollector();
                    m_cachedResults = pthCollector.collectPermissionToHolders(conn);
                    break;
                case "HolderToPermission":
                    PermissionCollector htpCollector = new PermissionCollector();
                    m_cachedResults = htpCollector.collectHolderToPermissions(conn);
                    break;
                case "PermissionHierarchyToChild":
                    PermissionCollector htcCollector = new PermissionCollector();
                    m_cachedResults = htcCollector.collectHierarchyToChild(conn);
                    break;
                case "PermissionHierarchyToParent":
                    PermissionCollector htpCollector2 = new PermissionCollector();
                    m_cachedResults = htpCollector2.collectHierarchyToParent(conn);
                    break;
                case "SystemPrivilege":
                    PermissionCollector spCollector = new PermissionCollector();
                    m_cachedResults = spCollector.collectSystemPrivileges(conn);
                    break;
                case "ObjectPrivilege":
                    PermissionCollector opCollector = new PermissionCollector();
                    m_cachedResults = opCollector.collectObjectPrivileges(conn);
                    break;
                default:
                    throw new DaaSException("Unknown search-class: " + searchClass, CommonImpl.TYPE_INVALID_REQUEST);
            }

            LOGGER.debug("Total results fetched: " + m_cachedResults.length());
            m_offset = 0;
            m_hasMore = m_cachedResults.length() > m_pageSize;

        } finally {
            HanaConnection.closeQuietly(conn);
        }
    }

    private JSONArray getNextPage() throws DaaSException {
        JSONArray page = new JSONArray();

        try {
            int end = Math.min(m_offset + m_pageSize, m_cachedResults.length());
            for (int i = m_offset; i < end; i++) {
                page.put(m_cachedResults.get(i));
            }
            m_offset = end;
            m_hasMore = m_offset < m_cachedResults.length();

            LOGGER.debug("Returning page of " + page.length() + " results (offset: " + m_offset +
                    ", total: " + m_cachedResults.length() + ", hasMore: " + m_hasMore + ")");
        } catch (JSONException e) {
            throw new DaaSException("Error building result page: " + e.getMessage());
        }

        return page;
    }
}
