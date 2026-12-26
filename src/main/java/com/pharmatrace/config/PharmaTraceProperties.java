package com.pharmatrace.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

@Component
@ConfigurationProperties(prefix = "pharmatrace")
public class PharmaTraceProperties {

    private String apiBaseUrl = "";
    private Cors cors = new Cors();
    private Long pollIntervalMs = 2000L;
    private Integer staleAfterSeconds = 8;
    private Rfid rfid = new Rfid();
    private String defaultBatchId = "VAX-B4920-COVID19";
    private String defaultProductName = "mRNA-1273 Specialized Vaccine (Cold-Chain Grade)";
    private Temperature temperature = new Temperature();
    private Humidity humidity = new Humidity();
    private Blockchain blockchain = new Blockchain();

    public static class Cors {
        private List<String> allowedOrigins = new ArrayList<>(List.of("*"));

        public List<String> getAllowedOrigins() {
            return allowedOrigins;
        }

        public void setAllowedOrigins(List<String> allowedOrigins) {
            this.allowedOrigins = allowedOrigins;
        }
    }

    public static class Rfid {
        private List<String> authorizedUids = new ArrayList<>(Arrays.asList(
                "2AF52B07", "659A1707"
        ));
        private List<String> tamperUids = new ArrayList<>(List.of("TAMPER99"));

        public List<String> getAuthorizedUids() {
            return authorizedUids;
        }

        public void setAuthorizedUids(List<String> authorizedUids) {
            this.authorizedUids = authorizedUids;
        }

        public List<String> getTamperUids() {
            return tamperUids;
        }

        public void setTamperUids(List<String> tamperUids) {
            this.tamperUids = tamperUids;
        }
    }

    public static class Temperature {
        private Double min = 2.0;
        private Double max = 8.0;

        public Double getMin() {
            return min;
        }

        public void setMin(Double min) {
            this.min = min;
        }

        public Double getMax() {
            return max;
        }

        public void setMax(Double max) {
            this.max = max;
        }
    }

    public static class Humidity {
        private Double min = 30.0;
        private Double max = 65.0;

        public Double getMin() {
            return min;
        }

        public void setMin(Double min) {
            this.min = min;
        }

        public Double getMax() {
            return max;
        }

        public void setMax(Double max) {
            this.max = max;
        }
    }

    public static class Blockchain {
        // Empty by default so hosted environments do not dial localhost RPC
        private String rpcUrl = "";
        private Long chainId = 1337L;
        private Integer connectTimeoutMs = 1200;

        public String getRpcUrl() {
            return rpcUrl;
        }

        public void setRpcUrl(String rpcUrl) {
            this.rpcUrl = rpcUrl;
        }

        public Long getChainId() {
            return chainId;
        }

        public void setChainId(Long chainId) {
            this.chainId = chainId;
        }

        public Integer getConnectTimeoutMs() {
            return connectTimeoutMs;
        }

        public void setConnectTimeoutMs(Integer connectTimeoutMs) {
            this.connectTimeoutMs = connectTimeoutMs;
        }
    }

    public String getApiBaseUrl() {
        return apiBaseUrl != null ? apiBaseUrl.trim() : "";
    }

    public void setApiBaseUrl(String apiBaseUrl) {
        this.apiBaseUrl = apiBaseUrl;
    }

    public Cors getCors() {
        return cors;
    }

    public void setCors(Cors cors) {
        this.cors = cors;
    }

    public Long getPollIntervalMs() {
        return pollIntervalMs != null ? pollIntervalMs : 2000L;
    }

    public void setPollIntervalMs(Long pollIntervalMs) {
        this.pollIntervalMs = pollIntervalMs;
    }

    public Integer getStaleAfterSeconds() {
        return staleAfterSeconds != null ? staleAfterSeconds : 8;
    }

    public void setStaleAfterSeconds(Integer staleAfterSeconds) {
        this.staleAfterSeconds = staleAfterSeconds;
    }

    public Rfid getRfid() {
        return rfid;
    }

    public void setRfid(Rfid rfid) {
        this.rfid = rfid;
    }

    public String getDefaultBatchId() {
        return defaultBatchId;
    }

    public void setDefaultBatchId(String defaultBatchId) {
        this.defaultBatchId = defaultBatchId;
    }

    public String getDefaultProductName() {
        return defaultProductName;
    }

    public void setDefaultProductName(String defaultProductName) {
        this.defaultProductName = defaultProductName;
    }

    public Temperature getTemperature() {
        return temperature;
    }

    public void setTemperature(Temperature temperature) {
        this.temperature = temperature;
    }

    public Humidity getHumidity() {
        return humidity;
    }

    public void setHumidity(Humidity humidity) {
        this.humidity = humidity;
    }

    public Blockchain getBlockchain() {
        return blockchain;
    }

    public void setBlockchain(Blockchain blockchain) {
        this.blockchain = blockchain;
    }
}
