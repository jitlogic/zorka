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
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */
package com.jitlogic.zorka.core;

import com.jitlogic.zorka.common.util.ZorkaUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

import static com.jitlogic.zorka.core.AgentConfigProps.MODULES_AUTO_PROP;
import static com.jitlogic.zorka.core.AgentConfigProps.MODULES_PROP;

/**
 * Configuration of removed features: the BeanShell scripts and the separate {@code zorka.https} server. Each case
 * gets one warning and is otherwise ignored; none counts as a configuration error, so a reload with an old
 * configuration still succeeds:
 *
 * <ul>
 * <li>key {@code scripts} (use {@code modules}) or {@code scripts.auto} (use {@code modules.auto}), also when
 * empty;</li>
 * <li>rule {@code auto.<prefix>} whose value is a script ({@code .bsh}): the rule is not used;</li>
 * <li>key {@code zorka.scripts.dir};</li>
 * <li>{@code .bsh} files under {@code zorka.scripts.dir} (if set) or {@code <zorka.home.dir>/scripts}: not
 * loaded; without a home directory they are not looked for;</li>
 * <li>keys {@code zorka.https} and {@code zorka.https.*} (use {@code zorka.http.tls}): one warning for all of them,
 * naming the keys and not their values, which may be passwords.</li>
 * </ul>
 */
public final class LegacyConfig {

    private static final Logger log = LoggerFactory.getLogger(LegacyConfig.class);

    private static final String SCRIPT_SUFFIX = ".bsh";
    private static final String SCRIPTS_KEY = "scripts";
    private static final String SCRIPTS_AUTO_KEY = "scripts.auto";
    private static final String SCRIPTS_DIR_KEY = "zorka.scripts.dir";
    private static final String SCRIPTS_DIR_DEFAULT = "scripts";
    private static final String AUTO_PREFIX = "auto.";
    private static final String HTTPS_KEY = "zorka.https";

    private LegacyConfig() {
    }

    /**
     * @param value value of an {@code auto.<prefix>} rule
     * @return true when it names a BeanShell script instead of a Module id
     */
    public static boolean isLegacyRule(String value) {
        return value != null && value.trim().endsWith(SCRIPT_SUFFIX);
    }

    /** Logs one warning for each case of configuration of a removed feature in {@code config}. */
    public static void warn(AgentConfig config) {
        if (config.get(SCRIPTS_KEY) != null) {
            log.warn("Configuration key '" + config.nameOf(SCRIPTS_KEY) + "' is ignored: BeanShell scripts are no "
                + "longer supported, use '" + config.nameOf(MODULES_PROP) + "'.");
        }
        if (config.get(SCRIPTS_AUTO_KEY) != null) {
            log.warn("Configuration key '" + config.nameOf(SCRIPTS_AUTO_KEY) + "' is ignored, use '"
                + config.nameOf(MODULES_AUTO_PROP) + "'.");
        }
        for (String key : new TreeSet<String>(config.getProperties().stringPropertyNames())) {
            if (key.startsWith(AUTO_PREFIX) && isLegacyRule(config.get(key))) {
                log.warn("Rule '" + config.nameOf(key) + " = " + config.get(key).trim() + "' is ignored: BeanShell "
                    + "scripts are no longer supported, name a module id.");
            }
        }

        String dir = config.get(SCRIPTS_DIR_KEY);
        if (dir != null) {
            log.warn("Configuration key '" + config.nameOf(SCRIPTS_DIR_KEY) + "' is ignored: BeanShell scripts are "
                + "no longer supported.");
        }
        if (config.getHomeDir() != null) {
            File scripts = dir != null && !dir.trim().isEmpty()
                ? new File(dir.trim())
                : new File(ZorkaUtil.path(config.getHomeDir(), SCRIPTS_DIR_DEFAULT));
            int n = countScripts(scripts);
            if (n > 0) {
                log.warn("Directory " + scripts.getPath() + " has " + n + " BeanShell script(s) (*" + SCRIPT_SUFFIX
                    + "): they are not loaded, BeanShell scripts are no longer supported.");
            }
        }

        warnHttps(config);
    }

    private static void warnHttps(AgentConfig config) {
        List<String> keys = new ArrayList<String>();
        for (String key : new TreeSet<String>(config.getProperties().stringPropertyNames())) {
            if (key.equals(HTTPS_KEY) || key.startsWith(HTTPS_KEY + ".")) {
                keys.add("'" + config.nameOf(key) + "'");
            }
        }
        if (!keys.isEmpty()) {
            log.warn("Configuration of the removed HTTPS server is ignored (" + ZorkaUtil.join(", ", keys)
                + "): for TLS on the built-in HTTP server set '" + config.nameOf("zorka.http") + " = yes' and '"
                + config.nameOf("zorka.http.tls") + " = yes' with '" + config.nameOf("zorka.http.keystore")
                + "' and '" + config.nameOf("zorka.http.keystore.pass") + "'.");
        }
    }

    private static int countScripts(File dir) {
        File[] files = dir.listFiles();
        if (files == null) {
            return 0;
        }
        int n = 0;
        for (File f : files) {
            if (f.isDirectory()) {
                n += countScripts(f);
            } else if (f.getName().endsWith(SCRIPT_SUFFIX)) {
                n++;
            }
        }
        return n;
    }
}
