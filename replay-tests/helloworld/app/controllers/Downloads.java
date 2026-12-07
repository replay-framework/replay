package controllers;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import play.mvc.Controller;
import play.mvc.results.RenderBinary;

/** Actions returning binary content in all the ways supported by {@link RenderBinary}. */
public class Downloads extends Controller {
  /** Big enough to be sent in multiple chunks by any server backend. */
  public static final int ROWS = 20_000;

  public static byte[] content() {
    StringBuilder csv = new StringBuilder(ROWS * 24);
    for (int i = 0; i < ROWS; i++) {
      csv.append(i).append(";row number ").append(i).append('\n');
    }
    return csv.toString().getBytes(UTF_8);
  }

  public RenderBinary file() throws IOException {
    File file = File.createTempFile("replay-download", ".csv");
    file.deleteOnExit();
    Files.write(file.toPath(), content());
    return new RenderBinary(file, "file.csv");
  }

  public RenderBinary streamWithLength() {
    byte[] content = content();
    return new RenderBinary(
        new ByteArrayInputStream(content), "stream-with-length.csv", content.length);
  }

  public RenderBinary streamWithoutLength() {
    return new RenderBinary(new ByteArrayInputStream(content()), "stream-without-length.csv");
  }

  /** The response body is read from the request body - long after the action has returned. */
  public RenderBinary echo() {
    return new RenderBinary(request.body, "echo.csv");
  }
}
