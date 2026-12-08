package play.mvc;

import java.util.Properties;
import java.util.regex.Pattern;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import play.Play;

/**
 * The path prefix under which the whole application is served (setting {@value #SETTING}), e.g.
 * "/myapp". By default, the application is served from the root ("/").
 *
 * <p>When it's set, all the routes (including static files and "/@status") get this prefix, and
 * the cookies are restricted to this path.
 */
@NullMarked
public final class ContextPath {
  /** The setting defining the context path of the application */
  public static final String SETTING = "http.path";

  private static final Pattern VALID_PATH = Pattern.compile("(/[A-Za-z0-9_.~-]+)+");
  private static final Pattern DOTS_ONLY_SEGMENT = Pattern.compile("/\\.+(/|$)");
  private static final Pattern TRAILING_SLASHES = Pattern.compile("/+$");

  /** The last parsed value of the setting: it's needed for every request, so we parse it once */
  private record Parsed(String setting, String contextPath) {}

  private static volatile Parsed lastParsed = new Parsed("", "");

  private ContextPath() {}

  /**
   * @param value e.g. "/myapp" or "/myapp/v2/"; {@code null}, blank or "/" means "no context path"
   * @return the context path without trailing slash, or empty string if there is no context path
   * @throws IllegalArgumentException if the value is not a valid path
   */
  public static String parse(@Nullable String value) {
    if (value == null || value.isBlank()) {
      return "";
    }
    String path = TRAILING_SLASHES.matcher(value.trim()).replaceFirst("");
    if (path.isEmpty()) {
      return "";
    }
    if (!VALID_PATH.matcher(path).matches() || DOTS_ONLY_SEGMENT.matcher(path).find()) {
      throw new IllegalArgumentException(
          "Unsupported context path: \""
              + value
              + "\" (expected a path like /myapp or /myapp/v2: it must start with a slash and"
              + " may contain only letters, digits and -_.~)");
    }
    return path;
  }

  /**
   * @return value of the setting {@value #SETTING} without trailing slash, or empty string if
   *     it's not set
   * @throws IllegalArgumentException if the setting has an unsupported value
   */
  public static String fromConfiguration(Properties configuration) {
    try {
      return parse(configuration.getProperty(SETTING));
    } catch (IllegalArgumentException e) {
      throw new IllegalArgumentException("Invalid setting " + SETTING + ": " + e.getMessage(), e);
    }
  }

  /** The context path of the running application (empty string if there is none) */
  public static String current() {
    String setting = Play.configuration.getProperty(SETTING);
    if (setting == null) {
      return "";
    }
    Parsed parsed = lastParsed;
    if (!parsed.setting.equals(setting)) {
      parsed = new Parsed(setting, fromConfiguration(Play.configuration));
      lastParsed = parsed;
    }
    return parsed.contextPath;
  }

  /**
   * The "Path" attribute of the cookies set by the framework (session, flash, validation errors,
   * language) and the default path of the custom cookies: the context path of the application, or
   * "/" if there is none. So several applications on the same domain don't see each other's
   * cookies.
   */
  public static String cookiePath() {
    String contextPath = current();
    return contextPath.isEmpty() ? "/" : contextPath;
  }

  /** Adds the context path to the given path of the application, e.g. "/foo" -> "/myapp/foo" */
  public static String prepend(String contextPath, String path) {
    if (contextPath.isEmpty()) {
      return path;
    }
    return path.startsWith("/") ? contextPath + path : contextPath + "/" + path;
  }
}
