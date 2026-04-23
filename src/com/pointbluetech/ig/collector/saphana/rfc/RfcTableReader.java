package com.pointbluetech.ig.collector.saphana.rfc;

import com.netiq.daas.common.DaaSException;
import com.sap.conn.jco.JCoFunction;
import com.sap.conn.jco.JCoParameterList;
import com.sap.conn.jco.JCoTable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads SAP ABAP tables via RFC_READ_TABLE with automatic fallback
 * to alternative function modules if the primary is unavailable.
 * <p>
 * Tries in order:
 * 1. RFC_READ_TABLE (standard, available on all SAP systems)
 * 2. /SAPDS/RFC_READ_TABLE (SAP DataServices variant, no 512-byte limit)
 * 3. /SAPDS/RFC_READ_TABLE2 (extended DataServices variant)
 * <p>
 * Once a working function module is found, it is cached for the
 * lifetime of the JVM to avoid repeated fallback attempts.
 */
public class RfcTableReader {

    static final Logger LOGGER = LoggerFactory.getLogger(RfcTableReader.class.getName());

    private static final String[] FUNCTION_CANDIDATES = {
            "RFC_READ_TABLE",
            "/SAPDS/RFC_READ_TABLE",
            "/SAPDS/RFC_READ_TABLE2"
    };

    // Cache the working function module name once discovered
    private static volatile String resolvedFunction = null;

    /**
     * Read rows from an SAP table, requesting only specific fields.
     * Automatically falls back to alternative function modules if
     * RFC_READ_TABLE is not available.
     *
     * @param connMgr    Active JCo connection manager
     * @param tableName  SAP table name (e.g., "AGR_DEFINE", "AGR_USERS")
     * @param filter     WHERE clause (without "WHERE"), or null
     * @param rowSkips   Rows to skip (pagination), 0 for start
     * @param rowCount   Max rows to return, 0 for unlimited
     * @param fieldNames Fields to request (restricts to avoid 512-byte limit)
     * @return List of maps, one per row, keyed by field name
     */
    public static List<Map<String, String>> readTable(JCoConnectionManager connMgr,
                                                       String tableName,
                                                       String filter,
                                                       int rowSkips,
                                                       int rowCount,
                                                       String... fieldNames) throws DaaSException {
        // If we already know which function works, use it directly
        if (resolvedFunction != null) {
            return executeReadTable(connMgr, resolvedFunction, tableName, filter, rowSkips, rowCount, fieldNames);
        }

        // Try each candidate until one works
        DaaSException lastError = null;
        for (String functionName : FUNCTION_CANDIDATES) {
            try {
                LOGGER.debug("Trying function module: " + functionName);
                List<Map<String, String>> results = executeReadTable(
                        connMgr, functionName, tableName, filter, rowSkips, rowCount, fieldNames);
                // Success — cache this function for future calls
                resolvedFunction = functionName;
                LOGGER.info("Using function module: " + functionName);
                return results;
            } catch (DaaSException e) {
                String msg = e.getMessage() != null ? e.getMessage() : "";
                // Only fall through on function-not-found or authorization errors
                if (msg.contains("not found") || msg.contains("not authorized") ||
                        msg.contains("JCO_ERROR_FUNCTION_NOT_FOUND") ||
                        msg.contains("NOT_AUTHORIZED") ||
                        msg.contains("FU_NOT_FOUND")) {
                    LOGGER.debug(functionName + " not available: " + msg);
                    lastError = e;
                } else {
                    // Real error (table issue, data issue) — don't try alternatives
                    throw e;
                }
            }
        }

        throw new DaaSException("No working RFC_READ_TABLE function module found. Last error: " +
                (lastError != null ? lastError.getMessage() : "unknown"));
    }

    /**
     * Execute a specific function module to read an SAP table.
     */
    private static List<Map<String, String>> executeReadTable(JCoConnectionManager connMgr,
                                                               String functionName,
                                                               String tableName,
                                                               String filter,
                                                               int rowSkips,
                                                               int rowCount,
                                                               String... fieldNames) throws DaaSException {
        LOGGER.debug(functionName + ": " + tableName +
                " (skip=" + rowSkips + ", count=" + rowCount +
                ", filter=" + (filter != null ? filter : "none") + ")");

        JCoFunction function = connMgr.createFunction(functionName);

        JCoParameterList importParams = function.getImportParameterList();
        importParams.setValue("QUERY_TABLE", tableName);

        if (rowSkips > 0) {
            importParams.setValue("ROWSKIPS", rowSkips);
        }
        if (rowCount > 0) {
            importParams.setValue("ROWCOUNT", rowCount);
        }

        JCoParameterList tableParams = function.getTableParameterList();

        // Restrict fields to avoid 512-byte DATA_BUFFER_EXCEEDED
        if (fieldNames != null && fieldNames.length > 0) {
            JCoTable fieldsInput = tableParams.getTable("FIELDS");
            for (String fieldName : fieldNames) {
                fieldsInput.appendRow();
                fieldsInput.setValue("FIELDNAME", fieldName);
            }
            LOGGER.debug("Restricted to " + fieldNames.length + " fields");
        }

        // Set filter (OPTIONS table)
        if (filter != null && !filter.isEmpty()) {
            JCoTable options = tableParams.getTable("OPTIONS");
            // Split long filters into 72-char chunks (OPTIONS.TEXT is 72 chars)
            List<String> chunks = splitFilter(filter, 72);
            for (String chunk : chunks) {
                options.appendRow();
                options.setValue("TEXT", chunk);
            }
        }

        connMgr.execute(function);

        // Parse results
        JCoTable fields = tableParams.getTable("FIELDS");
        JCoTable data = tableParams.getTable("DATA");

        return parseResults(functionName, fields, data);
    }

    /**
     * Parse the FIELDS and DATA tables into a list of maps.
     * DATA returns rows as fixed-width strings split by field offsets.
     */
    private static List<Map<String, String>> parseResults(String functionName, JCoTable fields, JCoTable data) {
        List<FieldMeta> fieldMetas = new ArrayList<>();
        for (int i = 0; i < fields.getNumRows(); i++) {
            fields.setRow(i);
            String name = fields.getString("FIELDNAME");
            int offset = fields.getInt("OFFSET");
            int length = fields.getInt("LENGTH");
            fieldMetas.add(new FieldMeta(name, offset, length));
            LOGGER.trace("Field: " + name + " offset=" + offset + " length=" + length);
        }

        List<Map<String, String>> results = new ArrayList<>();
        for (int i = 0; i < data.getNumRows(); i++) {
            data.setRow(i);
            String wa = data.getString("WA");

            Map<String, String> row = new HashMap<>();
            for (FieldMeta fm : fieldMetas) {
                String value;
                if (fm.offset >= wa.length()) {
                    value = "";
                } else if (fm.offset + fm.length > wa.length()) {
                    value = wa.substring(fm.offset).trim();
                } else {
                    value = wa.substring(fm.offset, fm.offset + fm.length).trim();
                }
                row.put(fm.name, value);
            }
            results.add(row);
        }

        LOGGER.debug(functionName + " returned " + results.size() + " rows");
        return results;
    }

    /**
     * Split a filter string into chunks that fit the OPTIONS.TEXT 72-char limit.
     */
    static List<String> splitFilter(String filter, int maxLen) {
        List<String> chunks = new ArrayList<>();
        if (filter.length() <= maxLen) {
            chunks.add(filter);
        } else {
            int pos = 0;
            while (pos < filter.length()) {
                int end = Math.min(pos + maxLen, filter.length());
                chunks.add(filter.substring(pos, end));
                pos = end;
            }
        }
        return chunks;
    }

    private static class FieldMeta {
        final String name;
        final int offset;
        final int length;

        FieldMeta(String name, int offset, int length) {
            this.name = name;
            this.offset = offset;
            this.length = length;
        }
    }
}
