package com.pointbluetech.ig.collector.saphana;

import com.netiq.daas.common.DaaSException;
import org.codehaus.jettison.json.JSONArray;
import org.codehaus.jettison.json.JSONException;
import org.codehaus.jettison.json.JSONObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

public class PermissionCollector {

    static final Logger LOGGER = LoggerFactory.getLogger(PermissionCollector.class.getName());

    // Roles list
    private static final String ROLES_QUERY =
            "SELECT ROLE_NAME, ROLE_ID, ROLE_MODE, CREATOR, CREATE_TIME, IS_COMPOSITE_ROLE " +
            "FROM SYS.ROLES ORDER BY ROLE_NAME";

    // Role-to-user assignments (permission -> holders)
    private static final String PERMISSION_TO_HOLDER_QUERY =
            "SELECT ROLE_NAME, GRANTEE " +
            "FROM SYS.GRANTED_ROLES WHERE GRANTEE_TYPE = 'USER' ORDER BY ROLE_NAME, GRANTEE";

    // User-to-role assignments (holder -> permissions)
    private static final String HOLDER_TO_PERMISSION_QUERY =
            "SELECT ROLE_NAME, GRANTEE " +
            "FROM SYS.GRANTED_ROLES WHERE GRANTEE_TYPE = 'USER' ORDER BY GRANTEE, ROLE_NAME";

    // Role-to-role hierarchy (parent -> child)
    private static final String HIERARCHY_TO_CHILD_QUERY =
            "SELECT ROLE_NAME, GRANTEE " +
            "FROM SYS.GRANTED_ROLES WHERE GRANTEE_TYPE = 'ROLE' ORDER BY ROLE_NAME, GRANTEE";

    // Role-to-role hierarchy (child -> parent)
    private static final String HIERARCHY_TO_PARENT_QUERY =
            "SELECT GRANTEE, ROLE_NAME " +
            "FROM SYS.GRANTED_ROLES WHERE GRANTEE_TYPE = 'ROLE' ORDER BY GRANTEE, ROLE_NAME";

    // System privileges granted to users
    private static final String SYSTEM_PRIVILEGES_QUERY =
            "SELECT PRIVILEGE, GRANTEE, GRANTOR, IS_GRANTABLE " +
            "FROM SYS.GRANTED_PRIVILEGES WHERE OBJECT_TYPE = '' AND GRANTEE_TYPE = 'USER' " +
            "ORDER BY PRIVILEGE, GRANTEE";

    // Object privileges granted to users
    private static final String OBJECT_PRIVILEGES_QUERY =
            "SELECT PRIVILEGE, OBJECT_TYPE, GRANTEE, SCHEMA_NAME, OBJECT_NAME, GRANTOR, IS_GRANTABLE " +
            "FROM SYS.GRANTED_PRIVILEGES WHERE OBJECT_TYPE <> '' AND GRANTEE_TYPE = 'USER' " +
            "ORDER BY PRIVILEGE, GRANTEE";

    public JSONArray collectPermissions(Connection conn) throws DaaSException {
        JSONArray results = new JSONArray();
        Statement stmt = null;
        ResultSet rs = null;

        try {
            LOGGER.debug("Collecting roles from SYS.ROLES");
            stmt = conn.createStatement();
            rs = stmt.executeQuery(ROLES_QUERY);

            while (rs.next()) {
                JSONObject role = new JSONObject();
                role.put("id", getString(rs, "ROLE_NAME"));
                role.put("displayName", getString(rs, "ROLE_NAME"));
                role.put("ROLE_ID", getString(rs, "ROLE_ID"));
                role.put("ROLE_MODE", getString(rs, "ROLE_MODE"));
                role.put("CREATOR", getString(rs, "CREATOR"));
                role.put("CREATE_TIME", getString(rs, "CREATE_TIME"));
                role.put("IS_COMPOSITE_ROLE", getString(rs, "IS_COMPOSITE_ROLE"));
                role.put("type", "ROLE");
                results.put(role);
            }

            LOGGER.debug("Roles collected: " + results.length());
        } catch (SQLException e) {
            throw new DaaSException("Error querying SYS.ROLES: " + e.getMessage());
        } catch (JSONException e) {
            throw new DaaSException("Error building permission JSON: " + e.getMessage());
        } finally {
            HanaConnection.closeQuietly(rs);
            HanaConnection.closeQuietly(stmt);
        }

        return results;
    }

    public JSONArray collectPermissionToHolders(Connection conn) throws DaaSException {
        JSONArray results = new JSONArray();
        Statement stmt = null;
        ResultSet rs = null;

        try {
            LOGGER.debug("Collecting permission-to-holder mappings");
            stmt = conn.createStatement();
            rs = stmt.executeQuery(PERMISSION_TO_HOLDER_QUERY);

            while (rs.next()) {
                JSONObject mapping = new JSONObject();
                mapping.put("group", getString(rs, "ROLE_NAME"));
                mapping.put("user", getString(rs, "GRANTEE"));
                results.put(mapping);
            }

            LOGGER.debug("Permission-to-holder mappings collected: " + results.length());
        } catch (SQLException e) {
            throw new DaaSException("Error querying SYS.GRANTED_ROLES for permission-to-holders: " + e.getMessage());
        } catch (JSONException e) {
            throw new DaaSException("Error building permission-to-holder JSON: " + e.getMessage());
        } finally {
            HanaConnection.closeQuietly(rs);
            HanaConnection.closeQuietly(stmt);
        }

        return results;
    }

    public JSONArray collectHolderToPermissions(Connection conn) throws DaaSException {
        JSONArray results = new JSONArray();
        Statement stmt = null;
        ResultSet rs = null;

        try {
            LOGGER.debug("Collecting holder-to-permission mappings");
            stmt = conn.createStatement();
            rs = stmt.executeQuery(HOLDER_TO_PERMISSION_QUERY);

            while (rs.next()) {
                JSONObject mapping = new JSONObject();
                mapping.put("permissionId", getString(rs, "ROLE_NAME"));
                mapping.put("accountId", getString(rs, "GRANTEE"));
                results.put(mapping);
            }

            LOGGER.debug("Holder-to-permission mappings collected: " + results.length());
        } catch (SQLException e) {
            throw new DaaSException("Error querying SYS.GRANTED_ROLES for holder-to-permissions: " + e.getMessage());
        } catch (JSONException e) {
            throw new DaaSException("Error building holder-to-permission JSON: " + e.getMessage());
        } finally {
            HanaConnection.closeQuietly(rs);
            HanaConnection.closeQuietly(stmt);
        }

        return results;
    }

    public JSONArray collectHierarchyToChild(Connection conn) throws DaaSException {
        JSONArray results = new JSONArray();
        Statement stmt = null;
        ResultSet rs = null;

        try {
            LOGGER.debug("Collecting permission hierarchy (parent-to-child)");
            stmt = conn.createStatement();
            rs = stmt.executeQuery(HIERARCHY_TO_CHILD_QUERY);

            while (rs.next()) {
                JSONObject mapping = new JSONObject();
                mapping.put("permissionId", getString(rs, "ROLE_NAME"));
                mapping.put("childPermissionId", getString(rs, "GRANTEE"));
                results.put(mapping);
            }

            LOGGER.debug("Hierarchy parent-to-child mappings collected: " + results.length());
        } catch (SQLException e) {
            throw new DaaSException("Error querying SYS.GRANTED_ROLES for hierarchy: " + e.getMessage());
        } catch (JSONException e) {
            throw new DaaSException("Error building hierarchy JSON: " + e.getMessage());
        } finally {
            HanaConnection.closeQuietly(rs);
            HanaConnection.closeQuietly(stmt);
        }

        return results;
    }

    public JSONArray collectHierarchyToParent(Connection conn) throws DaaSException {
        JSONArray results = new JSONArray();
        Statement stmt = null;
        ResultSet rs = null;

        try {
            LOGGER.debug("Collecting permission hierarchy (child-to-parent)");
            stmt = conn.createStatement();
            rs = stmt.executeQuery(HIERARCHY_TO_PARENT_QUERY);

            while (rs.next()) {
                JSONObject mapping = new JSONObject();
                mapping.put("permissionId", getString(rs, "GRANTEE"));
                mapping.put("parentPermissionId", getString(rs, "ROLE_NAME"));
                results.put(mapping);
            }

            LOGGER.debug("Hierarchy child-to-parent mappings collected: " + results.length());
        } catch (SQLException e) {
            throw new DaaSException("Error querying SYS.GRANTED_ROLES for hierarchy: " + e.getMessage());
        } catch (JSONException e) {
            throw new DaaSException("Error building hierarchy JSON: " + e.getMessage());
        } finally {
            HanaConnection.closeQuietly(rs);
            HanaConnection.closeQuietly(stmt);
        }

        return results;
    }

    public JSONArray collectSystemPrivileges(Connection conn) throws DaaSException {
        JSONArray results = new JSONArray();
        Statement stmt = null;
        ResultSet rs = null;

        try {
            LOGGER.debug("Collecting system privileges");
            stmt = conn.createStatement();
            rs = stmt.executeQuery(SYSTEM_PRIVILEGES_QUERY);

            while (rs.next()) {
                JSONObject priv = new JSONObject();
                priv.put("id", "SYSPRIV:" + getString(rs, "PRIVILEGE"));
                priv.put("displayName", getString(rs, "PRIVILEGE"));
                priv.put("GRANTEE", getString(rs, "GRANTEE"));
                priv.put("GRANTOR", getString(rs, "GRANTOR"));
                priv.put("IS_GRANTABLE", getString(rs, "IS_GRANTABLE"));
                priv.put("type", "SYSTEM_PRIVILEGE");
                results.put(priv);
            }

            LOGGER.debug("System privileges collected: " + results.length());
        } catch (SQLException e) {
            throw new DaaSException("Error querying system privileges: " + e.getMessage());
        } catch (JSONException e) {
            throw new DaaSException("Error building system privilege JSON: " + e.getMessage());
        } finally {
            HanaConnection.closeQuietly(rs);
            HanaConnection.closeQuietly(stmt);
        }

        return results;
    }

    public JSONArray collectObjectPrivileges(Connection conn) throws DaaSException {
        JSONArray results = new JSONArray();
        Statement stmt = null;
        ResultSet rs = null;

        try {
            LOGGER.debug("Collecting object privileges");
            stmt = conn.createStatement();
            rs = stmt.executeQuery(OBJECT_PRIVILEGES_QUERY);

            while (rs.next()) {
                JSONObject priv = new JSONObject();
                String schema = getString(rs, "SCHEMA_NAME");
                String object = getString(rs, "OBJECT_NAME");
                String privilege = getString(rs, "PRIVILEGE");
                priv.put("id", "OBJPRIV:" + schema + "." + object + "." + privilege);
                priv.put("displayName", privilege + " on " + schema + "." + object);
                priv.put("OBJECT_TYPE", getString(rs, "OBJECT_TYPE"));
                priv.put("GRANTEE", getString(rs, "GRANTEE"));
                priv.put("SCHEMA_NAME", schema);
                priv.put("OBJECT_NAME", object);
                priv.put("GRANTOR", getString(rs, "GRANTOR"));
                priv.put("IS_GRANTABLE", getString(rs, "IS_GRANTABLE"));
                priv.put("type", "OBJECT_PRIVILEGE");
                results.put(priv);
            }

            LOGGER.debug("Object privileges collected: " + results.length());
        } catch (SQLException e) {
            throw new DaaSException("Error querying object privileges: " + e.getMessage());
        } catch (JSONException e) {
            throw new DaaSException("Error building object privilege JSON: " + e.getMessage());
        } finally {
            HanaConnection.closeQuietly(rs);
            HanaConnection.closeQuietly(stmt);
        }

        return results;
    }

    private String getString(ResultSet rs, String columnName) throws SQLException {
        String value = rs.getString(columnName);
        return value != null ? value : "";
    }
}
