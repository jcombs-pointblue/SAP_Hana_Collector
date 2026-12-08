package com.pointbluetech.ig.collector.saphana.rfc;

import com.netiq.daas.common.DaaSException;
import com.sap.conn.jco.JCoFunction;
import com.sap.conn.jco.JCoParameterList;
import com.sap.conn.jco.JCoTable;
import org.codehaus.jettison.json.JSONException;
import org.codehaus.jettison.json.JSONObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;

/**
 * Reads SAP user data via BAPI function calls.
 * <p>
 * Uses BAPI_USER_GETLIST to get the user list, then BAPI_USER_GET_DETAIL
 * per user for account details. Also provides a fallback for reading
 * activity group assignments per-user (avoids the AGR_USERS table
 * size limitation with RFC_READ_TABLE).
 */
public class BapiUserReader {

    static final Logger LOGGER = LoggerFactory.getLogger(BapiUserReader.class.getName());

    /**
     * Get a list of all usernames via BAPI_USER_GETLIST.
     *
     * @param connMgr      Active JCo connection
     * @param dialogOnly   If true, only return dialog users (type A)
     * @return List of username strings
     */
    public static List<String> getUserList(JCoConnectionManager connMgr, boolean dialogOnly) throws DaaSException {
        JCoFunction function = connMgr.createFunction("BAPI_USER_GETLIST");

        JCoParameterList tableParams = function.getTableParameterList();

        if (dialogOnly) {
            JCoTable selExp = tableParams.getTable("SELECTION_EXP");
            selExp.appendRow();
            selExp.setValue("PARAMETER", "LOGONDATA");
            selExp.setValue("FIELD", "USTYP");
            selExp.setValue("OPTION", "EQ");
            selExp.setValue("LOW", "A");
        }

        connMgr.execute(function);

        // Check for errors in RETURN table
        JCoTable returnTable = tableParams.getTable("RETURN");
        checkBapiReturn(returnTable, "BAPI_USER_GETLIST");

        // Extract usernames
        JCoTable userList = tableParams.getTable("USERLIST");
        List<String> users = new ArrayList<>();
        for (int i = 0; i < userList.getNumRows(); i++) {
            userList.setRow(i);
            users.add(userList.getString("USERNAME"));
        }

        LOGGER.debug("BAPI_USER_GETLIST returned " + users.size() + " users");
        return users;
    }

    /**
     * Get detailed user data via BAPI_USER_GET_DETAIL.
     *
     * @param connMgr  Active JCo connection
     * @param username SAP username
     * @return JSONObject with user attributes
     */
    public static JSONObject getUserDetail(JCoConnectionManager connMgr, String username) throws DaaSException {
        JCoFunction function = connMgr.createFunction("BAPI_USER_GET_DETAIL");

        function.getImportParameterList().setValue("USERNAME", username);

        connMgr.execute(function);

        try {
            JSONObject user = new JSONObject();
            user.put("USERNAME", username);

            // ADDRESS structure
            JCoParameterList exportParams = function.getExportParameterList();
            com.sap.conn.jco.JCoStructure address = exportParams.getStructure("ADDRESS");
            user.put("FIRSTNAME", address.getString("FIRSTNAME"));
            user.put("LASTNAME", address.getString("LASTNAME"));
            user.put("FULLNAME", address.getString("FULLNAME"));
            user.put("E_MAIL", address.getString("E_MAIL"));
            user.put("DEPARTMENT", address.getString("DEPARTMENT"));
            user.put("FUNCTION", address.getString("FUNCTION"));

            // LOGONDATA structure
            com.sap.conn.jco.JCoStructure logonData = exportParams.getStructure("LOGONDATA");
            user.put("GLTGV", logonData.getString("GLTGV")); // Valid from
            user.put("GLTGB", logonData.getString("GLTGB")); // Valid to
            user.put("CLASS", logonData.getString("CLASS")); // User group for authorization check (SU01 Logon Data tab)
            String ustyp = logonData.getString("USTYP");
            user.put("USTYP", ustyp);
            user.put("userTypeName", mapUserType(ustyp));

            // DEFAULTS structure
            com.sap.conn.jco.JCoStructure defaults = exportParams.getStructure("DEFAULTS");
            user.put("LANGU", defaults.getString("LANGU"));

            // ISLOCKED structure
            com.sap.conn.jco.JCoStructure isLocked = exportParams.getStructure("ISLOCKED");
            String lockStatus = isLocked.getString("LOCAL_LOCK") + isLocked.getString("GLOB_LOCK");
            user.put("LOCKED", lockStatus.contains("L") ? "TRUE" : "FALSE");

            // Check if privileged (non-dialog user type)
            user.put("privileged", !"A".equals(ustyp) ? "true" : "false");

            // LASTMODIFIED structure
            com.sap.conn.jco.JCoStructure lastMod = exportParams.getStructure("LASTMODIFIED");
            user.put("MODDATE", lastMod.getString("MODDATE"));
            user.put("MODTIME", lastMod.getString("MODTIME"));

            return user;
        } catch (JSONException e) {
            throw new DaaSException("Error building user detail JSON for " + username + ": " + e.getMessage());
        }
    }

    /**
     * Get activity group (role) assignments for a specific user via BAPI_USER_GET_DETAIL.
     * This is the fallback method when RFC_READ_TABLE on AGR_USERS fails.
     *
     * @param connMgr  Active JCo connection
     * @param username SAP username
     * @return List of JSONObjects with permissionId and holderLink
     */
    public static List<JSONObject> getUserActivityGroups(JCoConnectionManager connMgr, String username) throws DaaSException {
        JCoFunction function = connMgr.createFunction("BAPI_USER_GET_DETAIL");
        function.getImportParameterList().setValue("USERNAME", username);

        connMgr.execute(function);

        JCoTable agTable = function.getTableParameterList().getTable("ACTIVITYGROUPS");

        List<JSONObject> assignments = new ArrayList<>();
        try {
            for (int i = 0; i < agTable.getNumRows(); i++) {
                agTable.setRow(i);
                JSONObject assignment = new JSONObject();
                assignment.put("holderLink", username);
                assignment.put("permissionId", "ROLE:" + agTable.getString("AGR_NAME"));
                assignment.put("startTime", getDateInMs(agTable.getString("FROM_DAT")));
                assignment.put("endTime", getDateInMs(agTable.getString("TO_DAT")));
                assignment.put("orgFlag", agTable.getString("ORG_FLAG"));
                assignments.add(assignment);
            }
        } catch (JSONException e) {
            throw new DaaSException("Error building activity group JSON for " + username + ": " + e.getMessage());
        }

        return assignments;
    }

    /**
     * Get profile assignments for a specific user via BAPI_USER_GET_DETAIL.
     */
    public static List<JSONObject> getUserProfiles(JCoConnectionManager connMgr, String username) throws DaaSException {
        JCoFunction function = connMgr.createFunction("BAPI_USER_GET_DETAIL");
        function.getImportParameterList().setValue("USERNAME", username);

        connMgr.execute(function);

        JCoTable profTable = function.getTableParameterList().getTable("PROFILES");

        List<JSONObject> assignments = new ArrayList<>();
        try {
            for (int i = 0; i < profTable.getNumRows(); i++) {
                profTable.setRow(i);
                JSONObject assignment = new JSONObject();
                assignment.put("holderLink", username);
                assignment.put("permissionId", profTable.getString("BAPIPROF"));
                assignment.put("profType", profTable.getString("BAPIPTEXT"));
                assignments.add(assignment);
            }
        } catch (JSONException e) {
            throw new DaaSException("Error building profile assignment JSON for " + username + ": " + e.getMessage());
        }

        return assignments;
    }

    private static String getDateInMs(String sapDate) {
        if (sapDate == null || sapDate.isEmpty() || "00000000".equals(sapDate)) return "";
        try {
            java.text.SimpleDateFormat sdf = new java.text.SimpleDateFormat("yyyyMMdd");
            sdf.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
            java.util.Date date = sdf.parse(sapDate);
            return String.valueOf(date.getTime());
        } catch (java.text.ParseException e) {
            LOGGER.debug("Could not parse SAP date: " + sapDate);
            return sapDate;
        }
    }

    private static String mapUserType(String ustyp) {
        if (ustyp == null) return "Unknown User Type";
        switch (ustyp) {
            case "A": return "Dialog User";
            case "B": return "System User";
            case "C": return "Communication User";
            case "L": return "Reference User (No Logon)";
            case "S": return "Service User";
            default: return "Unknown User Type";
        }
    }

    private static void checkBapiReturn(JCoTable returnTable, String functionName) throws DaaSException {
        for (int i = 0; i < returnTable.getNumRows(); i++) {
            returnTable.setRow(i);
            String type = returnTable.getString("TYPE");
            if ("E".equals(type) || "A".equals(type)) {
                String message = returnTable.getString("MESSAGE");
                throw new DaaSException(functionName + " error: " + message);
            }
        }
    }
}
