package com.pointbluetech.ig.collector.saphana.rfc;

import com.netiq.daas.common.CommonImpl;
import com.netiq.daas.common.DaaSException;
import org.codehaus.jettison.json.JSONArray;
import org.codehaus.jettison.json.JSONException;
import org.codehaus.jettison.json.JSONObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Map;

/**
 * Collector that uses SAP JCo/RFC to collect accounts and permissions
 * from the SAP ABAP application layer.
 * <p>
 * Accounts: BAPI_USER_GETLIST + BAPI_USER_GET_DETAIL (per user)
 * Permissions: RFC_READ_TABLE on AGR_DEFINE, AGR_TEXTS, AGR_AGRS
 * Assignments: RFC_READ_TABLE on AGR_USERS (with field restriction to stay
 *              under 512 bytes), or fallback to BAPI_USER_GET_DETAIL per-user
 */
public class RfcCollector {

    static final Logger LOGGER = LoggerFactory.getLogger(RfcCollector.class.getName());

    private RfcServiceParams m_serviceParams;
    private int m_pageSize = 500;
    private int m_offset = 0;
    private boolean m_hasMore = false;

    private String m_user;
    private String m_password;

    private JSONArray m_cachedResults;
    private JCoConnectionManager m_connMgr;

    public RfcCollector(RfcServiceParams params) {
        m_serviceParams = params;
        if (params.getPageSizeLimit() > 0) {
            m_pageSize = params.getPageSizeLimit();
        }
    }

    public void shutdown() {
        LOGGER.debug("RfcCollector shutdown");
        m_cachedResults = null;
        if (m_connMgr != null) {
            m_connMgr.disconnect();
            m_connMgr = null;
        }
    }

    public void testConnection() throws DaaSException {
        if (m_user == null || m_password == null) {
            throw new DaaSException("Credentials not set", CommonImpl.TYPE_INVALID_PARAMETER);
        }
        JCoConnectionManager connMgr = new JCoConnectionManager(
                m_serviceParams.buildJCoProperties(m_user, m_password));
        connMgr.testConnection();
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
        LOGGER.debug("Fetching results for search-class: " + searchClass);

        m_connMgr = new JCoConnectionManager(
                m_serviceParams.buildJCoProperties(m_user, m_password));
        m_connMgr.connect();

        try {
            switch (searchClass) {
                case "US_ACCOUNT":
                    m_cachedResults = collectAccounts(false);
                    break;
                case "US_IDENTITY":
                    m_cachedResults = collectAccounts(true);
                    break;
                case "ACTIVITYGROUP":
                    m_cachedResults = collectActivityGroups();
                    break;
                case "ACTIVITYGROUP_ASSIGNMENT":
                    m_cachedResults = collectActivityGroupAssignments();
                    break;
                case "ACTIVITYGROUP_HIERARCHY":
                    m_cachedResults = collectActivityGroupHierarchy();
                    break;
                default:
                    throw new DaaSException("Unknown search-class: " + searchClass, CommonImpl.TYPE_INVALID_REQUEST);
            }

            LOGGER.debug("Total results fetched: " + m_cachedResults.length());
            m_offset = 0;
            m_hasMore = m_cachedResults.length() > m_pageSize;
        } finally {
            m_connMgr.disconnect();
            m_connMgr = null;
        }
    }

    // ---- Account Collection ----

    private JSONArray collectAccounts(boolean dialogOnly) throws DaaSException {
        List<String> usernames = BapiUserReader.getUserList(m_connMgr, dialogOnly);
        JSONArray results = new JSONArray();

        LOGGER.debug("Collecting details for " + usernames.size() + " users");
        for (String username : usernames) {
            try {
                JSONObject detail = BapiUserReader.getUserDetail(m_connMgr, username);
                results.put(detail);
            } catch (DaaSException e) {
                LOGGER.warn("Failed to get detail for user " + username + ": " + e.getMessage());
                // Continue with next user rather than failing the entire collection
            }
        }
        return results;
    }

    // ---- Activity Group (Role) Collection ----

    private JSONArray collectActivityGroups() throws DaaSException {
        // Read role definitions from AGR_DEFINE (only need AGR_NAME)
        List<Map<String, String>> roles = RfcTableReader.readTable(
                m_connMgr, "AGR_DEFINE", null, 0, 0,
                "AGR_NAME");

        // Read role hierarchy to identify composite roles
        List<Map<String, String>> agrs = RfcTableReader.readTable(
                m_connMgr, "AGR_AGRS", null, 0, 0,
                "AGR_NAME", "CHILD_AGR");

        // Build set of composite role names
        java.util.Set<String> compositeRoles = new java.util.HashSet<>();
        for (Map<String, String> agr : agrs) {
            String agrName = agr.get("AGR_NAME");
            if (agrName != null) {
                compositeRoles.add(agrName);
            }
        }

        // Read role descriptions from AGR_TEXTS (filtered by language)
        String langCode = getSapLangFilter(m_serviceParams.getLanguage());
        List<Map<String, String>> texts = RfcTableReader.readTable(
                m_connMgr, "AGR_TEXTS", langCode, 0, 0,
                "AGR_NAME", "TEXT");

        // Build text lookup map
        java.util.Map<String, String> textMap = new java.util.HashMap<>();
        for (Map<String, String> text : texts) {
            String agrName = text.get("AGR_NAME");
            String desc = text.get("TEXT");
            if (agrName != null && desc != null) {
                textMap.put(agrName, desc);
            }
        }

        // Build result JSON
        JSONArray results = new JSONArray();
        try {
            for (Map<String, String> role : roles) {
                String agrName = role.get("AGR_NAME");
                if (agrName == null || agrName.isEmpty()) continue;

                JSONObject obj = new JSONObject();
                obj.put("permissionId", agrName);
                obj.put("name", agrName);
                String desc = textMap.get(agrName);
                if (desc != null) {
                    obj.put("description", desc);
                }
                obj.put("provAttribute", "ACTIVITYGROUPS:AGR_NAME");
                obj.put("assignable", true);
                obj.put("type", compositeRoles.contains(agrName) ? "Composite Role" : "Single Role");
                results.put(obj);
            }
        } catch (JSONException e) {
            throw new DaaSException("Error building activity group JSON: " + e.getMessage());
        }
        return results;
    }

    // ---- Activity Group Assignment (Permission-to-Holder) Collection ----

    /**
     * Collect role-to-user assignments.
     * Primary: RFC_READ_TABLE on AGR_USERS with only needed fields (avoids 512-byte limit).
     * Fallback: BAPI_USER_GET_DETAIL per user if RFC_READ_TABLE fails.
     */
    private JSONArray collectActivityGroupAssignments() throws DaaSException {
        String mode = m_serviceParams.getAssignmentMode();

        if ("bapi_per_user".equals(mode)) {
            LOGGER.debug("Using BAPI_USER_GET_DETAIL per-user mode for assignments");
            return collectAssignmentsViaBapi();
        }

        // Default: try RFC_READ_TABLE with restricted fields
        try {
            LOGGER.debug("Using RFC_READ_TABLE on AGR_USERS with restricted fields");
            return collectAssignmentsViaRfcReadTable();
        } catch (DaaSException e) {
            LOGGER.warn("RFC_READ_TABLE on AGR_USERS failed: " + e.getMessage());
            LOGGER.info("Falling back to BAPI_USER_GET_DETAIL per-user mode");
            return collectAssignmentsViaBapi();
        }
    }

    /**
     * Read AGR_USERS via RFC_READ_TABLE, requesting only the 5 fields we need.
     * AGR_NAME (30) + UNAME (12) + FROM_DAT (8) + TO_DAT (8) + COL_FLAG (1) = ~59 bytes,
     * well under the 512-byte limit.
     */
    private JSONArray collectAssignmentsViaRfcReadTable() throws DaaSException {
        List<Map<String, String>> rows = RfcTableReader.readTable(
                m_connMgr, "AGR_USERS", null, 0, 0,
                "AGR_NAME", "UNAME", "FROM_DAT", "TO_DAT", "COL_FLAG");

        JSONArray results = new JSONArray();
        try {
            for (Map<String, String> row : rows) {
                String uname = row.get("UNAME");
                String agrName = row.get("AGR_NAME");
                if (uname == null || uname.isEmpty() || agrName == null || agrName.isEmpty()) {
                    continue;
                }

                JSONObject assignment = new JSONObject();
                assignment.put("holderLink", uname);
                assignment.put("permissionId", agrName);

                String colFlag = row.get("COL_FLAG");
                assignment.put("revocable", !"X".equals(colFlag));

                String fromDat = row.get("FROM_DAT");
                String toDat = row.get("TO_DAT");
                if (fromDat != null) assignment.put("startTime", fromDat);
                if (toDat != null) assignment.put("endTime", toDat);

                results.put(assignment);
            }
        } catch (JSONException e) {
            throw new DaaSException("Error building assignment JSON: " + e.getMessage());
        }
        return results;
    }

    /**
     * Fallback: get assignments by calling BAPI_USER_GET_DETAIL for each user
     * and reading the ACTIVITYGROUPS table.
     */
    private JSONArray collectAssignmentsViaBapi() throws DaaSException {
        List<String> usernames = BapiUserReader.getUserList(m_connMgr, false);
        JSONArray results = new JSONArray();

        LOGGER.debug("Collecting activity group assignments for " + usernames.size() + " users via BAPI");
        for (String username : usernames) {
            try {
                List<JSONObject> userAssignments = BapiUserReader.getUserActivityGroups(m_connMgr, username);
                for (JSONObject assignment : userAssignments) {
                    results.put(assignment);
                }
            } catch (DaaSException e) {
                LOGGER.warn("Failed to get activity groups for user " + username + ": " + e.getMessage());
            }
        }
        return results;
    }

    // ---- Activity Group Hierarchy Collection ----

    private JSONArray collectActivityGroupHierarchy() throws DaaSException {
        List<Map<String, String>> rows = RfcTableReader.readTable(
                m_connMgr, "AGR_AGRS", null, 0, 0,
                "AGR_NAME", "CHILD_AGR");

        JSONArray results = new JSONArray();
        try {
            for (Map<String, String> row : rows) {
                String parent = row.get("AGR_NAME");
                String child = row.get("CHILD_AGR");
                if (parent == null || child == null) continue;

                JSONObject mapping = new JSONObject();
                mapping.put("permissionId", parent);
                mapping.put("childPermissionId", child);
                results.put(mapping);
            }
        } catch (JSONException e) {
            throw new DaaSException("Error building hierarchy JSON: " + e.getMessage());
        }
        return results;
    }

    // ---- Pagination ----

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

    // ---- Helpers ----

    private String getSapLangFilter(String lang) {
        if (lang == null || lang.isEmpty()) return null;
        String sapLang = lang.toUpperCase();
        // Map common ISO codes to SAP 1-char language codes
        if (sapLang.length() > 1) {
            switch (sapLang) {
                case "EN": sapLang = "E"; break;
                case "DE": sapLang = "D"; break;
                case "FR": sapLang = "F"; break;
                case "ES": sapLang = "S"; break;
                case "IT": sapLang = "I"; break;
                case "PT": sapLang = "P"; break;
                case "JA": sapLang = "J"; break;
                case "ZH": sapLang = "1"; break;
                case "RU": sapLang = "R"; break;
                default: sapLang = sapLang.substring(0, 1); break;
            }
        }
        return "SPRAS EQ '" + sapLang + "'";
    }
}
