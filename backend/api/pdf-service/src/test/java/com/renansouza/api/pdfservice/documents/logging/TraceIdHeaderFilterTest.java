package com.renansouza.api.pdfservice.documents.logging;

import io.micrometer.tracing.CurrentTraceContext;
import io.micrometer.tracing.TraceContext;
import io.micrometer.tracing.Tracer;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class TraceIdHeaderFilterTest {

    private final Tracer tracer = mock(Tracer.class);
    private final TraceIdHeaderFilter filter = new TraceIdHeaderFilter(tracer);

    @Test
    void addsTheTraceIdHeaderWhenThereIsATraceContext() throws Exception {
        var traceContext = mock(TraceContext.class);
        when(traceContext.traceId()).thenReturn("abc123");
        var current = mock(CurrentTraceContext.class);
        when(current.context()).thenReturn(traceContext);
        when(tracer.currentTraceContext()).thenReturn(current);
        var response = new MockHttpServletResponse();
        var chain = new MockFilterChain();

        filter.doFilter(new MockHttpServletRequest(), response, chain);

        assertThat(response.getHeader("X-Trace-Id")).isEqualTo("abc123");
        assertThat(chain.getRequest()).isNotNull(); // the chain continued
    }

    @Test
    void omitsTheHeaderWithoutATraceContext() throws Exception {
        var current = mock(CurrentTraceContext.class);
        when(current.context()).thenReturn(null);
        when(tracer.currentTraceContext()).thenReturn(current);
        var response = new MockHttpServletResponse();

        filter.doFilter(new MockHttpServletRequest(), response, new MockFilterChain());

        assertThat(response.getHeader("X-Trace-Id")).isNull();
    }

}
