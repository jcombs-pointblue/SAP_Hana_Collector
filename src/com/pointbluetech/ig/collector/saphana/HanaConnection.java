package com.pointbluetech.ig.collector.saphana;

import com.netiq.daas.common.DaaSException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Properties;

public class HanaConnection {

    static final Logger LOGGER = LoggerFactory.getLogger(HanaConnection.class.getName());

    private static final String HANA_DRIVER = "com.sap.db.jdbc.Driver";

    static {
        try {
            Class.forName(HANA_DRIVER);
        } catch (ClassNotFoundException e) {
            LOGGER.error("SAP HANA JDBC driver not found: " + HANA_DRIVER, e);
        }
    }

    public static Connection getConnection(ServiceParams params, String user, String password) throws DaaSException {
        String url = buildUrl(params);
        Properties props = buildProperties(params, user, password);

        LOGGER.debug("Connecting to SAP HANA at: " + url);
        try {
            Connection conn = DriverManager.getConnection(url, props);
            LOGGER.debug("Successfully connected to SAP HANA");
            return conn;
        } catch (SQLException e) {
            throw new DaaSException("Failed to connect to SAP HANA at " + url + ": " + e.getMessage());
        }
    }

    public static void testConnection(ServiceParams params, String user, String password) throws DaaSException {
        Connection conn = null;
        Statement stmt = null;
        ResultSet rs = null;
        try {
            conn = getConnection(params, user, password);
            stmt = conn.createStatement();
            rs = stmt.executeQuery("SELECT 1 FROM DUMMY");
            if (rs.next()) {
                LOGGER.debug("Connection test successful");
            } else {
                throw new DaaSException("Connection test failed: no result from SELECT 1 FROM DUMMY");
            }
        } catch (SQLException e) {
            throw new DaaSException("Connection test failed: " + e.getMessage());
        } finally {
            closeQuietly(rs);
            closeQuietly(stmt);
            closeQuietly(conn);
        }
    }

    private static String buildUrl(ServiceParams params) {
        StringBuilder url = new StringBuilder("jdbc:sap://");
        url.append(params.getHost());
        url.append(":").append(params.getPort());

        boolean hasParam = false;
        if (params.getDatabaseName() != null && !params.getDatabaseName().isEmpty()) {
            url.append("/?databaseName=").append(params.getDatabaseName());
            hasParam = true;
        }

        if (params.isUseSsl()) {
            url.append(hasParam ? "&" : "/?");
            url.append("encrypt=true");
            if (params.isTrustAllCerts()) {
                url.append("&validateCertificate=false");
            }
        }

        return url.toString();
    }

    private static Properties buildProperties(ServiceParams params, String user, String password) {
        Properties props = new Properties();
        props.setProperty("user", user);
        props.setProperty("password", password);

        if (params.getReadTimeout() > 0) {
            props.setProperty("communicationTimeout", String.valueOf(params.getReadTimeout() * 1000));
        }

        return props;
    }

    public static void closeQuietly(AutoCloseable closeable) {
        if (closeable != null) {
            try {
                closeable.close();
            } catch (Exception e) {
                LOGGER.debug("Error closing resource: " + e.getMessage());
            }
        }
    }
}
