/*
 * Copyright 2012-2020 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 * <p/>
 * This is free software. You can redistribute it and/or modify it under the
 * terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 * <p/>
 * This software is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more
 * details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */

package com.jitlogic.zorka.instrument.apache;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ZabbixKey;
import com.jitlogic.zorka.instrument.agent.JvmModule;
import com.jitlogic.zorka.instrument.agent.ZabbixModule;

/**
 * Tomcat monitoring (was {@code apache/tomcat.bsh}): requires {@link CatalinaModule} for request tracing, registers
 * the platform MBean server, and answers the {@code tomcat.*} Zabbix keys over the {@code Catalina:*} MBeans.
 */
public class TomcatModule extends AgentModule {

    private static final String MBS = "java";

    public TomcatModule(ModuleContext ctx) {
        super(ctx);
        JvmModule jvm = ctx.require(JvmModule.class);
        ctx.require(CatalinaModule.class);

        ZabbixModule.tagMetadata(ctx, "TOMCAT");

        jvm.autoregister();
    }

    /**
     * @param name thread pool name
     * @return busy threads in percent of the maximum; null when either is missing, 0.0 when either is 0 (Fix 6)
     */
    @ZabbixKey("tomcat.thread_util")
    public Double threadUtil(String name) {
        String bean = "Catalina:type=ThreadPool,name=" + name;
        Object busy = ctx.jmx().get(MBS, bean, "currentThreadsBusy");
        Object max = ctx.jmx().get(MBS, bean, "maxThreads");
        if (!(busy instanceof Number) || !(max instanceof Number)) {
            return null;
        }
        long b = ((Number) busy).longValue();
        long m = ((Number) max).longValue();
        if (b == 0 || m == 0) {
            return 0.0;
        }
        return 100.0 * b / m;
    }

    // Servlets

    @ZabbixKey("tomcat.servlet.discovery")
    public String servletDiscovery() {
        return ctx.jmx().discovery(MBS, "Catalina:j2eeType=Servlet,*",
            "j2eeType", "name", "WebModule", "J2EEApplication", "J2EEServer");
    }

    /** @return request count of a servlet */
    @ZabbixKey("tomcat.servlet.requests")
    public Object servletRequests(String server, String application, String module, String name) {
        return ctx.jmx().get(MBS, servlet(server, application, module, name), "requestCount");
    }

    /** @return error count of a servlet */
    @ZabbixKey("tomcat.servlet.errors")
    public Object servletErrors(String server, String application, String module, String name) {
        return ctx.jmx().get(MBS, servlet(server, application, module, name), "errorCount");
    }

    /** @return average processing time of a servlet over {@code horizon} */
    @ZabbixKey("tomcat.servlet.time")
    public Double servletTime(String server, String application, String module, String name, String horizon) {
        return ctx.jmx().rate(MBS, servlet(server, application, module, name),
            "processingTime", "requestCount", horizon);
    }

    /** @return {@code maxTimeCLR} of a servlet */
    @ZabbixKey("tomcat.servlet.peak")
    public Object servletPeak(String server, String application, String module, String name) {
        return ctx.jmx().get(MBS, servlet(server, application, module, name), "maxTimeCLR");
    }

    private static String servlet(String server, String application, String module, String name) {
        return "Catalina:j2eeType=Servlet,J2EEServer=" + server + ",J2EEApplication=" + application
            + ",WebModule=" + module + ",name=" + name;
    }

    // JSP pages

    @ZabbixKey("tomcat.jsp.discovery")
    public String jspDiscovery() {
        return ctx.jmx().discovery(MBS, "Catalina:type=JspMonitor,*",
            "type", "name", "WebModule", "J2EEApplication", "J2EEServer");
    }

    /** @return number of JSP pages loaded */
    @ZabbixKey("tomcat.jsp.count")
    public Object jspCount(String server, String application, String module, String name) {
        return ctx.jmx().get(MBS, jsp(server, application, module, name), "jspCount");
    }

    /** @return number of JSP reloads */
    @ZabbixKey("tomcat.jsp.reloads")
    public Object jspReloads(String server, String application, String module, String name) {
        return ctx.jmx().get(MBS, jsp(server, application, module, name), "jspReloadCount");
    }

    private static String jsp(String server, String application, String module, String name) {
        return "Catalina:type=JspMonitor,J2EEServer=" + server + ",J2EEApplication=" + application
            + ",WebModule=" + module + ",name=" + name;
    }
}
