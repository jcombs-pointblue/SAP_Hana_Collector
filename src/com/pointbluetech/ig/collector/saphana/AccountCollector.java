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

public class AccountCollector {

    static final Logger LOGGER = LoggerFactory.getLogger(AccountCollector.class.getName());

    private static final String ACCOUNT_QUERY =
            "SELECT USER_NAME, USER_ID, CREATOR, CREATE_TIME, LAST_SUCCESSFUL_CONNECT, " +
            "USER_DEACTIVATED, DEACTIVATION_TIME, PASSWORD_CHANGE_TIME, " +
            "IS_SAML_ENABLED, IS_KERBEROS_ENABLED " +
            "FROM SYS.USERS ORDER BY USER_NAME";

    public JSONArray collect(Connection conn) throws DaaSException {
        JSONArray results = new JSONArray();
        Statement stmt = null;
        ResultSet rs = null;

        try {
            LOGGER.debug("Executing account collection query");
            stmt = conn.createStatement();
            rs = stmt.executeQuery(ACCOUNT_QUERY);

            while (rs.next()) {
                JSONObject account = new JSONObject();
                account.put("USER_NAME", getString(rs, "USER_NAME"));
                account.put("USER_ID", getString(rs, "USER_ID"));
                account.put("CREATOR", getString(rs, "CREATOR"));
                account.put("CREATE_TIME", getString(rs, "CREATE_TIME"));
                account.put("LAST_SUCCESSFUL_CONNECT", getString(rs, "LAST_SUCCESSFUL_CONNECT"));
                account.put("USER_DEACTIVATED", getString(rs, "USER_DEACTIVATED"));
                account.put("DEACTIVATION_TIME", getString(rs, "DEACTIVATION_TIME"));
                account.put("PASSWORD_CHANGE_TIME", getString(rs, "PASSWORD_CHANGE_TIME"));
                account.put("IS_SAML_ENABLED", getString(rs, "IS_SAML_ENABLED"));
                account.put("IS_KERBEROS_ENABLED", getString(rs, "IS_KERBEROS_ENABLED"));
                results.put(account);
            }

            LOGGER.debug("Account collection complete. Total accounts: " + results.length());
        } catch (SQLException e) {
            throw new DaaSException("Error querying SYS.USERS: " + e.getMessage());
        } catch (JSONException e) {
            throw new DaaSException("Error building account JSON: " + e.getMessage());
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
