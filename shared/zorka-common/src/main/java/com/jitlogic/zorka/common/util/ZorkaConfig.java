/*
 * Copyright 2012-2020 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 *
 * ZORKA is free software. You can redistribute it and/or modify it under the
 * terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 *
 * ZORKA is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more
 * details.
 *
 * You should have received a copy of the GNU General Public License along with
 * ZORKA. If not, see <http://www.gnu.org/licenses/>.
 */

package com.jitlogic.zorka.common.util;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;


/**
 * Zorka Configuration handling class. 
 * 
 * All configuration files, log files etc. are located in files 
 * relative to a directory pointed by zorka.home.dir property:  
 * 
 * ${zorka.home.dir}/conf  - configuration files;
 * ${zorka.home.dir}/log   - log files;
 * 
 * @author rafal.lewczuk@jitlogic.com
 *
 */
public class ZorkaConfig {

    /** Logger */
    private static final Logger log = LoggerFactory.getLogger(ZorkaConfig.class);

    /** Configuration properties */
    protected Properties properties;

    /** Home directory */
	protected String homeDir;

	private Map<String,String> sysenv = System.getenv();
	private Properties sysprops = System.getProperties();

    /** A reference to {@code zorka.log.dir}, in any form that formatting leaves when it finds no value. */
    private static final Pattern LOG_DIR_REF =
            Pattern.compile("\\$\\{([^}]*\\|)?&?zorka\\.log\\.dir([|~][^}]*)?\\}");

    /** Keys whose value came from a literal layer. */
    private Set<String> literalKeys = Collections.emptySet();

    /** Agent key to the name shown in messages; null when no names were given. */
    private UnaryOperator<String> names;

    /** What {@link #missingDir} has reported. */
    private final Set<String> reportedMissingDirs = ConcurrentHashMap.newKeySet();


    public ZorkaConfig() {
        this(new Properties());
    }

    public ZorkaConfig(Properties properties) {
        this.properties = properties;
    }

    public String get(String key) {
        if (key.startsWith("$")) {
            return sysenv.get(key.substring(1));
        }
        if (key.startsWith("@")) {
            return sysprops.getProperty(key.substring(1));
        }
        if (key.startsWith("&")) {
            return get(key.substring(1));
        }
        String val = properties.getProperty(key);
        if (val == null || literalKeys.contains(key)) {
            return val;
        }
        return ObjectInspector.substitute(ObjectInspector.reCfgSubstPattern, val, this);
    }


    /** @return true when the value of the key came from a literal layer: it is never substituted */
    public boolean isLiteral(String key) {
        return literalKeys.contains(key);
    }


    public String get(String key, String defval) {
        String rslt = get(key);
        return rslt != null ? rslt : defval;
    }


    /**
     * Returns configuration properties.
     *
     * @return configuration properties
     */
    public Properties getProperties() {
        return properties;
    }


    public String getHomeDir() {
        return homeDir;
    }

    /**
     * Returns path to log directory: {@code <home>/log}, without a home directory {@code zorka.log.dir}.
     *
     * @return directory where agent will write its logs; null when there is neither
     */
    public String getLogDir() {
        if (homeDir != null) {
            return ZorkaUtil.path(homeDir, "log");
        }
        String dir = stringCfg("zorka.log.dir", "");
        return dir.isEmpty() ? null : dir;
    }


    /**
     * Whether a path needs the log directory and there is none: {@link #formatCfg} has left the reference in it, and
     * a directory of that name would be written to.
     *
     * @param formatted the path, already formatted
     */
    public boolean needsMissingLogDir(String formatted) {
        return getLogDir() == null && LOG_DIR_REF.matcher(formatted).find();
    }


    /**
     * Makes the missing directories of a log file when there is no home directory: nobody else has prepared them,
     * and the file trappers do not make them. With a home directory nothing is made or checked.
     *
     * @return false when there is no home directory and no directory that can be written to. The file trapper of
     *         {@code zorka.log} must not be installed then: it would drop every message, its own error included.
     *         Other file trappers log that error to the agent log when they open the file.
     */
    public boolean makeLogParentDirs(File logFile) {
        if (homeDir != null) {
            return true;
        }
        File dir = logFile.getAbsoluteFile().getParentFile();
        if (dir == null) {
            return true;
        }
        dir.mkdirs();
        return dir.isDirectory() && dir.canWrite();
    }



    /**
     * Returns default configuration properties. This is read from property file embedded
     * in agent jar file.
     *
     * @return default configuration properties.
     */
    public static Properties defaultProperties(String path) {
        Properties props = new Properties();

        InputStream is = null;

        try {
            is = AgentResources.open(path);
            props.load(is);
            is.close();
        } catch (IOException e) {
            log.error("Error loading property file", e);
        } finally {
            ZorkaUtil.close(is);
        }

        return props;
    }


    public Properties loadCfg(Properties properties, String propPath, boolean verbose) {
        InputStream is = null;
        try {
            is = new FileInputStream(propPath);
            properties.load(is);
            return properties;
        } catch (IOException e) {
            if (verbose) {
                log.error("Error loading property file: " + propPath, e);
            }
        } finally {
            ZorkaUtil.close(is);
        }

        return null;
    }


    /**
     * Formats string containing references to zorka properties.
     *
     * @param input zorka properties
     *
     * @return
     */
    public String formatCfg(String input) {
        return properties == null ? input : ObjectInspector.substitute(ObjectInspector.reVarSubstPattern, input, this);
    }


    public List<String> listCfg(String key, String...defVals) {
        String s = get(key);

        if (s != null) {
            String[] ss = s.split(",");
            List<String> lst = new ArrayList<String>(ss.length);
            for (String str : ss) {
                str = str.trim();
                if (str.length() > 0) {
                    lst.add(str);
                }
            }
            return lst;
        } else {
            return Arrays.asList(defVals);
        }
    }

    public Map<String,String> mapCfg(String key, Map<String,String> defVals) {
        Map<String,String> rslt = new HashMap<String, String>();
        rslt.putAll(defVals);

        String prefix = key + ".";

        for (String k : getProperties().stringPropertyNames()) {
            if (k.startsWith(prefix) && k.length() > prefix.length()) {
                String v = stringCfg(k, null);
                if (v != null) {
                    rslt.put(k.substring(prefix.length()), v);
                }
            }
        }

        return rslt;
    }

    public Map<String,String> mapCfg(String key, String... defVals) {
        Map<String,String> dv = new HashMap<String, String>();
        for (int i = 1; i < defVals.length; i+=2) {
            dv.put(defVals[i-1],defVals[i]);
        }
        return mapCfg(key, dv);
    }


    private static Map<String,Long> kilos = ZorkaUtil.map(
            "k", 1024L, "K", 1024L,
            "m", 1024 * 1024L, "M", 1024 * 1024L,
            "g", 1024 * 1024 * 1024L, "G", 1024 * 1024 * 1024L,
            "t", 1024 * 1024 * 1024 * 1024L, "T", 1024 * 1024 * 1024 * 1024L);


    private static Pattern kiloRe = Pattern.compile("^([0-9]+)([kKmMgGtT])$");


    public Long kiloCfg(String key, Long defval) {
        String s = get(key);

        long multi = 1L;

        if (s != null) {
            Matcher matcher = kiloRe.matcher(s);

            if (matcher.matches()) {
                s = matcher.group(1);
                multi = kilos.get(matcher.group(2));
            }
        }

        try {
            if (s != null) {
                return Long.parseLong(s.trim()) * multi;
            } else {
                return defval;
            }
        } catch (NumberFormatException e) {
            markError("Cannot parse key '" + nameOf(key) + "' -> '" + s + "'. Returning default value of " + defval + ".", e);
            return defval;
        }
    }


    public String stringCfg(String key, String defval) {
        String s = get(key);

        return s != null ? s.trim() : defval;
    }


    public Long longCfg(String key, Long defval) {
        String s = get(key);

        try {
            if (s != null) {
                return Long.parseLong(s.trim());
            } else {
                return defval;
            }
        } catch (NumberFormatException e) {
            markError("Cannot parse key '" + nameOf(key) + "' -> '" + s + "'. Returning default value of " + defval + ".", e);
            return defval;
        }
    }


    public Integer intCfg(String key, Integer defval) {
        String s = get(key);

        try {
            if (s != null) {
                return Integer.parseInt(s.trim());
            } else {
                return defval;
            }
        } catch (NumberFormatException e) {
            markError("Cannot parse key '" + nameOf(key) + "' -> '" + s + "'. Returning default value of " + defval + ".", e);
            return defval;
        }
    }


    /**
     * The one place that knows the words of a boolean setting.
     *
     * @return true for {@code true} and {@code yes}, false for {@code false} and {@code no}, in any case and with spaces
     *         around; null for any other text and for null
     */
    public static Boolean boolValue(String value) {
        if (value == null) {
            return null;
        }
        String s = value.trim();
        if (s.equalsIgnoreCase("true") || s.equalsIgnoreCase("yes")) {
            return Boolean.TRUE;
        }
        return s.equalsIgnoreCase("false") || s.equalsIgnoreCase("no") ? Boolean.FALSE : null;
    }


    public Boolean boolCfg(String key, Boolean defval) {
        String s = get(key);

        if (s != null) {
            Boolean value = boolValue(s);

            if (value != null) {
                return value;
            }
            markError("Invalid value for '" + nameOf(key) + "' -> '" + s.trim() + "'. Setting default value of '" + defval, null);
        }

        return defval;
    }

    protected void markError(String msg, Throwable e) {
        log.error(msg, e);
    }

    public boolean hasCfg(String key) {
        String s = get(key);

        return s != null && s.trim().length() > 0;
    }


    public void setCfg(String key, Object val) {
        properties.setProperty(key, ""+val);
    }

    public static int parseInt(String val, Integer defVal, String msg) {
        if (val != null && val.matches("\\d+")) {
            try {
                return Integer.parseInt(val);
            } catch (NumberFormatException e) {
                // All digits, but too large for an int: same as a value that is not a number.
            }
        }

        if (defVal != null) {
            return defVal;
        } else {
            throw new ZorkaConfigException("Cannot parse " + msg, val);
        }
    }

    public static String parseStr(String val, Pattern regex, String defVal, String msg) {
        if (val != null && (regex == null || regex.matcher(val).matches())) {
            return val;
        } else if (defVal != null) {
            return defVal;
        } else {
            throw new ZorkaConfigException(msg, null);
        }
    }

    public static boolean parseBool(String val, Boolean defVal, String msg) {

        if (val != null) {
          if ("yes".equalsIgnoreCase(val) || "true".equals(val)) {
              return true;
          } else if ("no".equalsIgnoreCase(val) || "false".equals(val)) {
              return false;
          } else {
              throw new ZorkaConfigException(msg, null);
          }
        } else if (defVal != null) {
            return defVal;
        } else {
            throw new ZorkaConfigException(msg, null);
        }
    }

    /**
     * Loads the configuration: the bundled defaults, with a home directory {@code <home>/<fname>} over them and
     * {@code zorka.home.dir}, then the layers in their order. Without a home directory there is no
     * {@code zorka.home.dir}, whatever a layer says.
     *
     * @param home    home directory of the agent, or null
     * @param fname   name of the configuration file in the home directory
     * @param defPath resource with the bundled defaults
     */
    protected void loadLayers(String home, String fname, String defPath, List<ConfigLayer> layers) {
        homeDir = home;
        Properties props = defaultProperties(defPath);
        if (home != null) {
            // Into the same object: a file that breaks off half-way keeps what was read before.
            loadCfg(props, ZorkaUtil.path(home, fname), true);
            props.put("zorka.home.dir", home);
        }
        Set<String> literal = new HashSet<String>();
        for (ConfigLayer layer : layers) {
            layer.putInto(props, literal);
        }
        if (home == null) {
            props.remove("zorka.home.dir");
        }
        properties = props;
        literalKeys = literal;
    }


    /** @return {@code <home>/<name>}, or null without a home directory */
    public File homeFile(String name) {
        return homeDir != null ? new File(homeDir, name) : null;
    }


    /** @return the name of the key to show in messages: the key itself when no names were given */
    public String nameOf(String key) {
        return nameOf(key, key);
    }


    /** @return the name given for the key, or {@code unnamed} when no names were given */
    public String nameOf(String key, String unnamed) {
        return names != null ? names.apply(key) : unnamed;
    }


    /**
     * Says that a setting has no effect for want of a directory: one message for each key, counted as a
     * configuration error.
     *
     * @param key     the setting that has no effect
     * @param dirKeys the settings of which one would give the directory
     */
    public void missingDir(String key, String... dirKeys) {
        missingDirFor(nameOf(key), dirKeys);
    }


    /**
     * {@link #missingDir} for what no configuration key names.
     *
     * @param subject what has no effect, as the message shows it
     * @return the message
     */
    public String missingDirFor(String subject, String... dirKeys) {
        StringBuilder sb = new StringBuilder(subject).append(" has no effect: there is no home directory. Set ");
        for (int i = 0; i < dirKeys.length; i++) {
            sb.append(i > 0 ? " or " : "").append(nameOf(dirKeys[i]));
        }
        String msg = sb.append('.').toString();
        if (reportedMissingDirs.add(subject)) {
            markError(msg, null);
        }
        return msg;
    }


    /** Sets the names that messages show for Agent keys; subclasses call it before anything is read. */
    protected void setNames(UnaryOperator<String> names) {
        this.names = names;
    }

}
