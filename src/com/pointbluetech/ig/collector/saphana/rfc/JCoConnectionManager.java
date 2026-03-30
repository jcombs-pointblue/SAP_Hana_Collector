package com.pointbluetech.ig.collector.saphana.rfc;

import com.netiq.daas.common.DaaSException;
import com.netiq.daas.common.UUID;
import com.sap.conn.jco.JCoContext;
import com.sap.conn.jco.JCoDestination;
import com.sap.conn.jco.JCoDestinationManager;
import com.sap.conn.jco.JCoException;
import com.sap.conn.jco.JCoFunction;
import com.sap.conn.jco.JCoRepository;
import com.sap.conn.jco.ext.DestinationDataEventListener;
import com.sap.conn.jco.ext.DestinationDataProvider;
import com.sap.conn.jco.ext.Environment;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Properties;

/**
 * Manages SAP JCo RFC connections. Wraps the JCo destination lifecycle
 * and provides helper methods for creating/executing function objects.
 */
public class JCoConnectionManager {

    static final Logger LOGGER = LoggerFactory.getLogger(JCoConnectionManager.class.getName());

    private final String destinationId;
    private final Properties connectionProperties;
    private JCoDestination destination;
    private JCoRepository repository;
    private boolean sessionStarted = false;

    private static volatile InMemoryDestinationProvider provider;

    public JCoConnectionManager(Properties jcoProperties) {
        this.destinationId = UUID.generate().toString();
        this.connectionProperties = jcoProperties;
    }

    /**
     * Establish the RFC connection and begin a stateful session.
     */
    public void connect() throws DaaSException {
        try {
            registerProvider();
            provider.addDestination(destinationId, connectionProperties);

            destination = JCoDestinationManager.getDestination(destinationId);
            repository = destination.getRepository();

            JCoContext.begin(destination);
            sessionStarted = true;

            LOGGER.debug("RFC connection established, destination: " + destinationId);
        } catch (JCoException e) {
            throw mapException(e);
        }
    }

    /**
     * Test the connection by pinging the SAP system.
     */
    public void testConnection() throws DaaSException {
        try {
            registerProvider();
            provider.addDestination(destinationId, connectionProperties);

            destination = JCoDestinationManager.getDestination(destinationId);
            destination.ping();

            LOGGER.debug("Connection test successful");
        } catch (JCoException e) {
            throw mapException(e);
        } finally {
            disconnect();
        }
    }

    /**
     * Create a JCo function object for the given BAPI/RFC function module name.
     */
    public JCoFunction createFunction(String functionName) throws DaaSException {
        try {
            JCoFunction function = repository.getFunction(functionName);
            if (function == null) {
                throw new DaaSException("Function module not found: " + functionName);
            }
            return function;
        } catch (JCoException e) {
            throw mapException(e);
        }
    }

    /**
     * Execute a JCo function on the current connection.
     */
    public void execute(JCoFunction function) throws DaaSException {
        try {
            function.execute(destination);
        } catch (JCoException e) {
            throw mapException(e);
        }
    }

    /**
     * End the session and release resources.
     */
    public void disconnect() {
        if (sessionStarted && destination != null) {
            try {
                JCoContext.end(destination);
            } catch (JCoException e) {
                LOGGER.debug("Error ending JCo session: " + e.getMessage());
            }
            sessionStarted = false;
        }
        if (provider != null) {
            provider.removeDestination(destinationId);
        }
        destination = null;
        repository = null;
    }

    public JCoDestination getDestination() {
        return destination;
    }

    public String getLanguage() {
        return connectionProperties.getProperty("jco.client.lang");
    }

    private static synchronized void registerProvider() {
        if (provider == null) {
            provider = new InMemoryDestinationProvider();
            try {
                Environment.registerDestinationDataProvider(provider);
            } catch (IllegalStateException e) {
                // Already registered — this is fine
                LOGGER.debug("DestinationDataProvider already registered");
            }
        }
    }

    private DaaSException mapException(JCoException e) {
        String msg = "RFC error: " + e.getMessage();
        LOGGER.error(msg, e);
        if (e.getGroup() == JCoException.JCO_ERROR_LOGON_FAILURE) {
            return new DaaSException(msg, 5, "fatal", e);
        }
        return new DaaSException(msg, e);
    }

    /**
     * In-memory DestinationDataProvider so we don't need files on disk.
     * Thread-safe via ConcurrentHashMap.
     */
    static class InMemoryDestinationProvider implements DestinationDataProvider {

        private final java.util.concurrent.ConcurrentHashMap<String, Properties> destinations =
                new java.util.concurrent.ConcurrentHashMap<>();
        private DestinationDataEventListener listener;

        void addDestination(String id, Properties props) {
            destinations.put(id, props);
        }

        void removeDestination(String id) {
            destinations.remove(id);
        }

        @Override
        public Properties getDestinationProperties(String destinationName) {
            return destinations.get(destinationName);
        }

        @Override
        public void setDestinationDataEventListener(DestinationDataEventListener listener) {
            this.listener = listener;
        }

        @Override
        public boolean supportsEvents() {
            return true;
        }
    }
}
