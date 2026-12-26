package com.liftsync.config;

import com.liftsync.config.i18n.InternationalizationConfig;
import com.liftsync.config.i18n.MessageResolver;
import com.liftsync.model.log.LogReason;
import com.liftsync.service.log.SystemLogService;
import jakarta.servlet.http.Part;
import org.jspecify.annotations.NonNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.multipart.support.StandardServletMultipartResolver;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import java.util.Collection;
import java.util.Locale;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isA;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringJUnitWebConfig(GlobalExceptionHandlerTest.MvcConfig.class)
class GlobalExceptionHandlerTest {

    @Autowired
    private WebApplicationContext context;

    @MockitoBean
    private SystemLogService systemLogService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    @Test
    void malformedJsonReturnsLocalizedBadRequestWithoutLogging() throws Exception {
        mockMvc.perform(post("/test/requests")
                        .locale(Locale.of("es"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\":"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Falta el cuerpo de la solicitud o no es válido."));

        verifyNoInteractions(systemLogService);
    }

    @Test
    void unsupportedMethodReturnsMethodNotAllowedWithAllowHeader() throws Exception {
        mockMvc.perform(put("/test/requests"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(header().string(HttpHeaders.ALLOW, "POST"))
                .andExpect(jsonPath("$.message").value("This HTTP method is not allowed for this endpoint."));

        verifyNoInteractions(systemLogService);
    }

    @Test
    void uploadRejectedDuringMultipartParsingReturnsContentTooLarge() throws Exception {
        mockMvc.perform(servletContext -> {
                    MockHttpServletRequest request = new MockHttpServletRequest(servletContext, "POST", "/test/uploads") {
                        @Override
                        public @NonNull Collection<Part> getParts() {
                            throw new IllegalStateException("Upload size limit exceeded");
                        }
                    };
                    request.setContentType(MediaType.MULTIPART_FORM_DATA_VALUE);
                    return request;
                })
                .andExpect(status().is(413))
                .andExpect(jsonPath("$.message").value("The upload exceeds the allowed size."));

        verifyNoInteractions(systemLogService);
    }

    @Test
    void unsupportedContentTypeReturnsSupportedMediaInHeader() throws Exception {
        mockMvc.perform(post("/test/requests").contentType(MediaType.TEXT_PLAIN).content("hello"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(header().string(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE))
                .andExpect(jsonPath("$.message").value("The request content type is not supported."));

        verifyNoInteractions(systemLogService);
    }

    @Test
    void unsupportedAcceptTypeReturnsNotAcceptable() throws Exception {
        mockMvc.perform(post("/test/requests")
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.TEXT_PLAIN)
                        .content("{\"value\":1}"))
                .andExpect(status().isNotAcceptable())
                .andExpect(jsonPath("$.message").value("The requested response format is not available."));

        verifyNoInteractions(systemLogService);
    }

    @Test
    void invalidParameterTypeReturnsBadRequest() throws Exception {
        mockMvc.perform(get("/test/parameters").param("count", "not-a-number"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("The request is invalid."));

        verifyNoInteractions(systemLogService);
    }

    @Test
    void missingParameterKeepsSpecificMessage() throws Exception {
        mockMvc.perform(get("/test/parameters"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Required parameter count is missing"));
    }

    @Test
    void unknownRouteReturnsNotFound() throws Exception {
        mockMvc.perform(get("/test/missing"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("The requested resource was not found."));

        verifyNoInteractions(systemLogService);
    }

    @Test
    void unexpectedExceptionStillReturnsInternalServerErrorAndIsLogged() throws Exception {
        mockMvc.perform(get("/test/failure"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.message").value("An unexpected error occurred. Please try again later."));

        verify(systemLogService).error(eq(LogReason.UNHANDLED_EXCEPTION), eq(GlobalExceptionHandler.class),
                eq("Unhandled exception"), isA(IllegalStateException.class));
    }

    @TestConfiguration(proxyBeanMethods = false)
    @EnableWebMvc
    @Import({GlobalExceptionHandler.class, MessageResolver.class, InternationalizationConfig.class, TestController.class})
    static class MvcConfig {

        @Bean
        StandardServletMultipartResolver multipartResolver() {
            return new StandardServletMultipartResolver();
        }
    }

    @TestComponent
    @RestController
    static class TestController {

        @PostMapping(path = "/test/requests", consumes = MediaType.APPLICATION_JSON_VALUE,
                produces = MediaType.APPLICATION_JSON_VALUE)
        TestBody request(@RequestBody TestBody body) {
            return body;
        }

        @PostMapping(path = "/test/uploads", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
        void upload() {
        }

        @GetMapping("/test/parameters")
        int parameter(@RequestParam("count") int count) {
            return count;
        }

        @GetMapping("/test/failure")
        void fail() {
            throw new IllegalStateException("Internal details");
        }
    }

    record TestBody(int value) {
    }
}
