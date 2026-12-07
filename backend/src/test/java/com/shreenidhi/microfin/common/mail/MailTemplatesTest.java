package com.shreenidhi.microfin.common.mail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import org.junit.jupiter.api.Test;

class MailTemplatesTest {

    private final MailTemplates templates = new MailTemplates();

    @Test
    void rendersTemplateWithModelValues() {
        String html = templates.render("test-mail", Map.of("name", "Asha", "amount", "1,500.00"));

        assertThat(html).contains("Hello <span>Asha</span>").contains("Amount: <span>1,500.00</span>");
    }

    @Test
    void throwsIllegalArgumentWhenTemplateMissing() {
        assertThatThrownBy(() -> templates.render("does-not-exist", Map.of()))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("does-not-exist");
    }
}

