package com.shreenidhi.microfin.common.messaging;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Configuration properties for outbound SMS and WhatsApp message senders. */
@ConfigurationProperties("app.messaging")
public class MessagingProperties {

    private ChannelConfig sms = new ChannelConfig();
    private ChannelConfig whatsapp = new ChannelConfig();

    public ChannelConfig getSms() {
        return sms;
    }

    public void setSms(ChannelConfig sms) {
        this.sms = sms != null ? sms : new ChannelConfig();
    }

    public ChannelConfig getWhatsapp() {
        return whatsapp;
    }

    public void setWhatsapp(ChannelConfig whatsapp) {
        this.whatsapp = whatsapp != null ? whatsapp : new ChannelConfig();
    }

    public static class ChannelConfig {
        private String provider = "log";

        public String getProvider() {
            return provider;
        }

        public void setProvider(String provider) {
            this.provider = provider;
        }
    }
}
