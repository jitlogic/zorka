package org.springframework.messaging.simp;

/** Test stub under Spring's name. */
public class SimpMessageMappingInfo {

    private final String pattern;

    public SimpMessageMappingInfo(String pattern) {
        this.pattern = pattern;
    }

    public String getPattern() {
        return pattern;
    }
}
