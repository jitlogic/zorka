package com.example.http.mvc;

/** Stands for Spring's {@code ModelAndView}: {@code getViewName()} and {@code getView()}. Not instrumented. */
public class MvcModelAndView {

    private final String viewName;
    private final Object view;

    public MvcModelAndView(String viewName, Object view) {
        this.viewName = viewName;
        this.view = view;
    }

    public String getViewName() {
        return viewName;
    }

    public Object getView() {
        return view;
    }

    /** A {@code View} object. */
    public static class RedirectView {
    }
}
