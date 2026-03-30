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
 * Reads SAP ABAP tables via RFC_READ_TABLE.
 * <p>
 * Handles the 512-byte row width limitation by only requesting
 * specific fields needed for each collection type.
 */
public class RfcTableReader {

    static final Logger LOGGER = LoggerFactory.getLogger(RfcTableReader.class.getName());

    private static final String RFC_READ_TABLE = "RFC_READ_TABLE";

    /**
     * Read rows from an SAP table via RFC_READ_TABLE.
     *
     * @param connMgr   Active JCo connection manager
     * @param tableName SAP table name (e.g., "AGR_DEFINE", "AGR_USERS")
     * @param filter    WHERE clause (without the word "WHERE"), or null for no filter
     * @param rowSkips  Number of rows to skip (for pagination), 0 for start
     * @param rowCount  Max rows to return, 0 for unlimited
     * @return List of maps, one per row, keyed by field name
     */
    /**
     * Read rows from an SAP table, requesting only specific fields.
     * This avoids the 512-byte DATA_BUFFER_EXCEEDED error by keeping
     * the combined field width under the limit.
     */
    public static List<Map<String, String>> readTable(JCoConnectionManager connMgr,
                                                       String tableName,
                                                       String filter,
                                                       int rowSkips,
                                                       int rowCount,
                                                       String... fieldNames) throws DaaSException {
        LOGGER.debug("RFC_READ_TABLE: " + tableName +
                " (skip=" + rowSkips + ", count=" + rowCount +
                ", filter=" + (filter != null ? filter : "none") + ")");

        JCoFunction function = connMgr.createFunction(RFC_READ_TABLE);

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

        return parseResults(fields, data);
    }

    /**
     * Parse the FIELDS and DATA tables from RFC_READ_TABLE into a list of maps.
     * DATA returns rows as fixed-width strings that must be split by field offsets.
     */
    private static List<Map<String, String>> parseResults(JCoTable fields, JCoTable data) {
        // Build field metadata: name, offset, length
        List<FieldMeta> fieldMetas = new ArrayList<>();
        for (int i = 0; i < fields.getNumRows(); i++) {
            fields.setRow(i);
            String name = fields.getString("FIELDNAME");
            int offset = fields.getInt("OFFSET");
            int length = fields.getInt("LENGTH");
            fieldMetas.add(new FieldMeta(name, offset, length));
            LOGGER.trace("Field: " + name + " offset=" + offset + " length=" + length);
        }

        // Parse each data row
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

        LOGGER.debug("RFC_READ_TABLE returned " + results.size() + " rows");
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
