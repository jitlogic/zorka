package ch.qos.logback.classic;

/** Fake of Logback's level: {@code toString()} is its name. */
public class Level {
    public static final Level OFF = new Level("OFF");
    public static final Level ERROR = new Level("ERROR");
    public static final Level WARN = new Level("WARN");
    public static final Level INFO = new Level("INFO");
    public static final Level DEBUG = new Level("DEBUG");
    public static final Level TRACE = new Level("TRACE");
    public static final Level ALL = new Level("ALL");

    private final String levelStr;

    private Level(String levelStr) {
        this.levelStr = levelStr;
    }

    public static Level toLevel(String name) {
        for (Level l : new Level[]{OFF, ERROR, WARN, INFO, DEBUG, TRACE, ALL}) {
            if (l.levelStr.equals(name)) {
                return l;
            }
        }
        throw new IllegalArgumentException(name);
    }

    @Override
    public String toString() {
        return levelStr;
    }
}
