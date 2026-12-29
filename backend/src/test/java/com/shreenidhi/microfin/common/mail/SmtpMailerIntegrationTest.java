package com.shreenidhi.microfin.common.mail;

import static org.assertj.core.api.Assertions.assertThat;

import com.icegreen.greenmail.junit5.GreenMailExtension;
import com.icegreen.greenmail.util.DummySSLServerSocketFactory;
import com.icegreen.greenmail.util.GreenMailUtil;
import com.icegreen.greenmail.util.ServerSetupTest;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.mail.javamail.JavaMailSenderImpl;

/** Verifies real SMTP MIME assembly, HTML template rendering, attachment, and STARTTLS via GreenMail (T-26 I11). */
class SmtpMailerIntegrationTest {

    @RegisterExtension
    static GreenMailExtension greenMail = new GreenMailExtension(ServerSetupTest.SMTP.dynamicPort())
        .withPerMethodLifecycle(true);

    @Test // I11
    void sendsHtmlMailWithAttachmentOverStartTls() throws Exception {
        greenMail.setUser("mailer@shreenidhi.local", "smtp-secret");

        try (ServerSocket proxyServer = new ServerSocket(0)) {
            int proxyPort = proxyServer.getLocalPort();
            Thread relayThread = Thread.ofVirtual().start(() -> relayStartTls(proxyServer, greenMail.getSmtp().getPort()));

            MailProperties mailProps = new MailProperties();
            mailProps.setFromAddress("no-reply@shreenidhi.local");
            mailProps.setFromName("Shreenidhi Finance");

            SmtpMailProperties smtpProps = new SmtpMailProperties();
            smtpProps.setHost("localhost");
            smtpProps.setPort(proxyPort);
            smtpProps.setUsername("mailer@shreenidhi.local");
            smtpProps.setPassword("smtp-secret");

            SmtpMailer mailer = new SmtpMailer(mailProps, smtpProps, new MailTemplates()) {
                @Override
                JavaMailSenderImpl buildSender(String host) {
                    JavaMailSenderImpl sender = super.buildSender(host);
                    Properties p = sender.getJavaMailProperties();
                    assertThat(p.getProperty("mail.smtp.starttls.enable")).isEqualTo("true");
                    assertThat(p.getProperty("mail.smtp.starttls.required")).isEqualTo("true");
                    p.put("mail.smtp.ssl.trust", "*");
                    p.put("mail.smtp.ssl.checkserveridentity", "false");
                    return sender;
                }
            };

            byte[] attachmentBytes = "col1,col2\n1,2\n".getBytes(StandardCharsets.UTF_8);
            mailer.send(new MailMessage(
                List.of("ops@shreenidhi.local"),
                "Daily Collection Report — Business (24-12-2026)",
                "report-scheduled",
                Map.of(
                    "reportName", "Daily Collection Report",
                    "workspace", "Business",
                    "branch", "All branches",
                    "period", "24-12-2026",
                    "rowCount", 4),
                List.of(new MailAttachment("daily-collection.xlsx",
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                    attachmentBytes))));

            relayThread.join(5000);
        }

        MimeMessage[] received = greenMail.getReceivedMessages();
        assertThat(received).hasSize(1);
        MimeMessage msg = received[0];
        assertThat(msg.getSubject()).isEqualTo("Daily Collection Report — Business (24-12-2026)");
        assertThat(msg.getAllRecipients()[0].toString()).isEqualTo("ops@shreenidhi.local");
        assertThat(msg.getContent()).isInstanceOf(MimeMultipart.class);

        String rawDump = GreenMailUtil.getWholeMessage(msg);
        assertThat(rawDump).contains("Daily Collection Report");
        assertThat(rawDump).contains("daily-collection.xlsx");
    }

    private static void relayStartTls(ServerSocket proxyServer, int backendPort) {
        try (Socket client = proxyServer.accept();
             Socket backend = new Socket("localhost", backendPort)) {
            BufferedReader clientIn = new BufferedReader(new InputStreamReader(client.getInputStream(), StandardCharsets.US_ASCII));
            OutputStream clientOut = client.getOutputStream();
            BufferedReader backendIn = new BufferedReader(new InputStreamReader(backend.getInputStream(), StandardCharsets.US_ASCII));
            OutputStream backendOut = backend.getOutputStream();

            String greeting = backendIn.readLine();
            clientOut.write((greeting + "\r\n").getBytes(StandardCharsets.US_ASCII));
            clientOut.flush();

            String ehlo = clientIn.readLine();
            if (ehlo != null) {
                clientOut.write("250-localhost\r\n250-AUTH PLAIN LOGIN\r\n250 STARTTLS\r\n".getBytes(StandardCharsets.US_ASCII));
                clientOut.flush();
            }

            String startTlsCmd = clientIn.readLine();
            if (startTlsCmd != null && startTlsCmd.toUpperCase().startsWith("STARTTLS")) {
                clientOut.write("220 2.0.0 Ready to start TLS\r\n".getBytes(StandardCharsets.US_ASCII));
                clientOut.flush();

                KeyStore ks = new DummySSLServerSocketFactory().getKeyStore();
                KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
                kmf.init(ks, "changeit".toCharArray());
                SSLContext sslCtx = SSLContext.getInstance("TLS");
                sslCtx.init(kmf.getKeyManagers(), null, null);

                try (SSLSocket tlsClient = (SSLSocket) sslCtx.getSocketFactory().createSocket(client, null, false)) {
                    tlsClient.setUseClientMode(false);
                    tlsClient.startHandshake();

                    Thread up = Thread.ofVirtual().start(() -> pipe(tlsClient, backend));
                    pipeBackend(backendIn, backendOut, tlsClient);
                    up.join(2000);
                }
            }
        } catch (Exception ignored) {
            // handled by test assertions
        }
    }

    private static void pipe(Socket from, Socket to) {
        try {
            from.getInputStream().transferTo(to.getOutputStream());
        } catch (Exception ignored) {
            // closed on shutdown
        }
    }

    private static void pipeBackend(BufferedReader backendIn, OutputStream unused, Socket tlsClient) {
        try {
            OutputStream clientOut = tlsClient.getOutputStream();
            String line;
            while ((line = backendIn.readLine()) != null) {
                clientOut.write((line + "\r\n").getBytes(StandardCharsets.US_ASCII));
                clientOut.flush();
            }
        } catch (Exception ignored) {
            // closed on shutdown
        }
    }
}

