package com.shreenidhi.microfin.common.web;

import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.context.Scope;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor;
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class RequestIdSpanAttributeTest {

    @Test
    void attachesRequestIdAttributeToActiveSpan() throws Exception {
        InMemorySpanExporter exporter = InMemorySpanExporter.create();
        try (SdkTracerProvider tracerProvider = SdkTracerProvider.builder()
            .addSpanProcessor(SimpleSpanProcessor.create(exporter))
            .build()) {
            Tracer tracer = tracerProvider.get("test");
            RequestIdFilter filter = new RequestIdFilter();
            MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/test/me");
            request.addHeader(RequestIdFilter.HEADER, "req-123");
            MockHttpServletResponse response = new MockHttpServletResponse();

            Span span = tracer.spanBuilder("http-request").startSpan();
            try (Scope ignored = span.makeCurrent()) {
                filter.doFilter(request, response, new MockFilterChain());
            } finally {
                span.end();
            }

            assertThat(exporter.getFinishedSpanItems())
                .hasSize(1)
                .first()
                .extracting(SpanData::getAttributes)
                .satisfies(attrs ->
                    assertThat(attrs.get(AttributeKey.stringKey("sn.request_id"))).isEqualTo("req-123"));
        }
    }
}
