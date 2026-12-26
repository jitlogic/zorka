package com.jitlogic.zico.app.web;

import com.jitlogic.zico.collector.TraceStore;
import com.jitlogic.zico.console.Console;
import com.jitlogic.zico.console.SpanViews;
import com.jitlogic.zico.console.UiSettings;
import java.time.Clock;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Configuration shared by the console and the JSON API. */
@Configuration(proxyBeanMethods = false)
public class WebConfig implements WebMvcConfigurer {

    /** Where the files of {@code zico-console} are on the class path. */
    private static final String CONSOLE_FILES = "classpath:/com/jitlogic/zico/console/static/";

    /** {@code zico.ui.*}; bound here, as the console knows no Spring. */
    @Bean
    UiSettings uiSettings(Environment environment) {
        return Binder.get(environment).bindOrCreate("zico.ui", UiSettings.class);
    }

    @Bean
    Console console(TraceStore store, Clock clock, UiSettings ui) {
        return new Console(store, clock, ui, "/", "/zico/js/htmx.min.js");
    }

    /** For the JSON API, until it moves into the console. */
    @Bean
    SpanViews spanViews(UiSettings ui, TraceStore store) {
        return new SpanViews(ui, store);
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        registry.addResourceHandler("/css/zico.css", "/js/zico.js", "/js/theme.js")
                .addResourceLocations(CONSOLE_FILES);
        // htmx is at the URL it has in Embedded zico. A variable, not the literal name: for a pattern without one,
        // Spring looks up the whole path below the location, and there is no zico/js/ there.
        registry.addResourceHandler("/zico/js/{file:htmx\\.min\\.js}")
                .addResourceLocations(CONSOLE_FILES + "js/");
    }
}
