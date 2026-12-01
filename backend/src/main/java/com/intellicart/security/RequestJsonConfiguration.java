package com.intellicart.security;

import com.fasterxml.jackson.core.StreamReadConstraints;
import java.util.List;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
class RequestJsonConfiguration implements WebMvcConfigurer {
    private static final StreamReadConstraints REQUEST_LIMITS = StreamReadConstraints.builder()
        .maxDocumentLength(32_768)
        .maxNestingDepth(16)
        .maxNameLength(128)
        .maxNumberLength(32)
        .maxStringLength(4096)
        .build();

    @Override
    public void extendMessageConverters(List<HttpMessageConverter<?>> converters) {
        for (HttpMessageConverter<?> converter : converters) {
            if (converter instanceof MappingJackson2HttpMessageConverter jackson) {
                // Keep provider response parsing independent of browser JSON request limits.
                var requestMapper = jackson.getObjectMapper().copy();
                requestMapper.getFactory().setStreamReadConstraints(REQUEST_LIMITS);
                jackson.setObjectMapper(requestMapper);
            }
        }
    }
}
