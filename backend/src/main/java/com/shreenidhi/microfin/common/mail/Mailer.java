package com.shreenidhi.microfin.common.mail;

/** Outbound email sender abstraction. */
public interface Mailer {

    void send(MailMessage msg);
}

