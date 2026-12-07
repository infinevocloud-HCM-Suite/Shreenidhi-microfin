package com.shreenidhi.microfin.common.mail;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Component;
import org.thymeleaf.context.Context;
import org.thymeleaf.exceptions.TemplateInputException;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

/** Renders Thymeleaf mail templates from {@code classpath:mail/<templateCode>.html}. */
@Component
public class MailTemplates {

    private final SpringTemplateEngine templateEngine;

    public MailTemplates() {
        ClassLoaderTemplateResolver resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("mail/");
        resolver.setSuffix(".html");
        resolver.setTemplateMode(TemplateMode.HTML);
        resolver.setCharacterEncoding(StandardCharsets.UTF_8.name());
        resolver.setCheckExistence(true);
        resolver.setCacheable(true);

        SpringTemplateEngine engine = new SpringTemplateEngine();
        engine.setTemplateResolver(resolver);
        this.templateEngine = engine;
    }

    public String render(String templateCode, Map<String, Object> model) {
        if (templateCode == null || templateCode.isBlank()) {
            throw new IllegalArgumentException("Template code must not be blank");
        }
        Context context = new Context(Locale.ENGLISH, model == null ? Map.of() : model);
        try {
            return templateEngine.process(templateCode, context);
        } catch (TemplateInputException ex) {
            throw new IllegalArgumentException("Mail template not found: " + templateCode, ex);
        }
    }
}

