package com.pointbluetech.ig.collector.saphana.rfc.offline;

import com.netiq.daas.common.CommonImpl;
import com.pointbluetech.ig.collector.saphana.rfc.RfcCollectionService;
import org.codehaus.jettison.json.JSONArray;
import org.codehaus.jettison.json.JSONObject;

import java.io.Console;
import java.util.Scanner;

/**
 * Test jig for the RFC Account Collector using a Message Server connection.
 * Connects to a real SAP system to collect user accounts.
 *
 * Usage: Run as a Java application. You will be prompted for connection
 * parameters and credentials.
 */
public class RfcAccountTestJig {

    public static void main(String[] args) {
        RfcAccountTestJig testJig = new RfcAccountTestJig();
        testJig.run();
    }

    public void run() {
        Scanner scanner = new Scanner(System.in);

        try {
            // Gather connection parameters
            System.out.println("=== SAP RFC Account Collection Test ===");
            System.out.println("Connection type: Message Server");
            System.out.println();

            System.out.print("Message Server Host: ");
            String msgServer = scanner.nextLine().trim();

            System.out.print("System ID (SID): ");
            String systemId = scanner.nextLine().trim();

            System.out.print("Logon Group [PUBLIC]: ");
            String logonGroup = scanner.nextLine().trim();
            if (logonGroup.isEmpty()) logonGroup = "PUBLIC";

            System.out.print("Client Number [100]: ");
            String clientStr = scanner.nextLine().trim();
            int client = clientStr.isEmpty() ? 100 : Integer.parseInt(clientStr);

            System.out.print("Language [EN]: ");
            String language = scanner.nextLine().trim();
            if (language.isEmpty()) language = "EN";

            System.out.print("Username: ");
            String user = scanner.nextLine().trim();

            String password;
            Console console = System.console();
            if (console != null) {
                password = new String(console.readPassword("Password: "));
            } else {
                System.out.print("Password: ");
                password = scanner.nextLine().trim();
            }

            System.out.print("Page size [100]: ");
            String pageSizeStr = scanner.nextLine().trim();
            int pageSize = pageSizeStr.isEmpty() ? 100 : Integer.parseInt(pageSizeStr);

            String authInfo = user + ":" + password;

            // Build config JSON (matches the format IG sends to setConfigData)
            JSONObject configData = buildConfigData(
                    msgServer, systemId, logonGroup, client, language, pageSize);

            System.out.println();
            System.out.println("--- Configuration ---");
            System.out.println(configData.toString(2));
            System.out.println();

            // Create and configure the service
            RfcCollectionService service = new RfcCollectionService();
            service.setConfigData("testjig-trace", 3, "testjig-instance", configData);

            // Test connection
            System.out.println("--- Testing Connection ---");
            service.serviceTest(authInfo);
            System.out.println("Connection test PASSED");
            System.out.println();

            // Execute account collection
            System.out.println("--- Collecting Accounts ---");
            JSONObject request = buildRequest("US_ACCOUNT", authInfo);

            String token = null;
            int totalCount = 0;
            int chunkNum = 0;

            do {
                chunkNum++;
                JSONObject result = service.executeJSONChunkRequest(request, token, pageSize);

                String status = result.getString(CommonImpl.STATUS);
                JSONArray results = result.getJSONArray(CommonImpl.RESULTS);
                int count = results.length();
                totalCount += count;

                System.out.println("Chunk " + chunkNum + ": " + count + " accounts (status: " + status + ")");

                // Print first few accounts in detail
                int printLimit = Math.min(count, chunkNum == 1 ? 5 : 0);
                for (int i = 0; i < printLimit; i++) {
                    JSONObject account = results.getJSONObject(i);
                    System.out.println("  [" + (i + 1) + "] " + account.optString("USERNAME")
                            + " | " + account.optString("FULLNAME")
                            + " | Type: " + account.optString("userTypeName")
                            + " | Locked: " + account.optString("LOCKED")
                            + " | Email: " + account.optString("E_MAIL"));
                }
                if (count > printLimit && printLimit > 0) {
                    System.out.println("  ... (" + (count - printLimit) + " more)");
                }

                // Check for more chunks
                token = result.optString(CommonImpl.MORE_TOKEN, null);
                if (token != null && !token.isEmpty()) {
                    System.out.println("  More results available, fetching next chunk...");
                } else {
                    token = null;
                }

            } while (token != null);

            System.out.println();
            System.out.println("=== Collection Complete ===");
            System.out.println("Total accounts collected: " + totalCount);
            System.out.println("Chunks: " + chunkNum);

            // Shutdown
            service.shutdown();

        } catch (Exception e) {
            System.err.println("ERROR: " + e.getMessage());
            e.printStackTrace();
        } finally {
            scanner.close();
        }
    }

    /**
     * Build config JSON in the format that IG sends to setConfigData.
     * Uses the service-parms array with name/value objects and
     * a views array with view-parms.
     */
    private JSONObject buildConfigData(String msgServer, String systemId,
                                        String logonGroup, int client,
                                        String language, int pageSize) throws Exception {
        JSONArray serviceParms = new JSONArray();
        serviceParms.put(svcParam("connection_type", "MSGServer"));
        serviceParms.put(svcParam("msg-server", msgServer));
        serviceParms.put(svcParam("system-id", systemId));
        serviceParms.put(svcParam("logon-group", logonGroup));
        serviceParms.put(svcParam("client", client));
        serviceParms.put(svcParam("language-code", language));
        serviceParms.put(svcParam("page-size-limit", pageSize));
        serviceParms.put(svcParam("use_snc", 0));
        serviceParms.put(svcParam("assignment-mode", "rfc_read_table"));
        serviceParms.put(svcParam("chunk-request-ttl", 120));

        // View parms with search-class
        JSONArray viewParms = new JSONArray();
        viewParms.put(svcParam("search-class", "US_ACCOUNT"));

        JSONObject view = new JSONObject();
        view.put("name", "account");
        view.put("view-parms", viewParms);
        view.put("input-transforms", new JSONArray());

        JSONArray views = new JSONArray();
        views.put(view);

        JSONObject config = new JSONObject();
        config.put("service-identifier", "SAPRFCAccountCollector-TestJig");
        config.put("class", "com.pointbluetech.ig.collector.saphana.rfc.RfcCollectionService");
        config.put("service-parms", serviceParms);
        config.put("views", views);

        return config;
    }

    private JSONObject buildRequest(String searchClass, String authInfo) throws Exception {
        JSONObject request = new JSONObject();
        request.put("search-class", searchClass);
        request.put(CommonImpl.DAAS_AUTH_ATTR, authInfo);
        request.put("read-attrs", new JSONArray().put("*"));
        return request;
    }

    private static JSONObject svcParam(String name, Object value) throws Exception {
        JSONObject param = new JSONObject();
        param.put("name", name);
        param.put("value", value);
        return param;
    }
}
