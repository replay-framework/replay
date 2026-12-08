package play.mvc;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import org.apache.commons.codec.binary.Base64;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import play.Play;
import play.libs.Signer;
import play.mvc.results.Forbidden;

public class FlashStoreTest {
  private final Signer signer = mock(Signer.class); // Tested by itself in SignerTest
  private final FlashStore store = new FlashStore(signer);
  private final Http.Request request = new Http.Request();
  private final Http.Response response = new Http.Response();

  @AfterEach
  public void tearDown() {
    Play.configuration.remove(ContextPath.SETTING);
  }

  @Test
  public void flash_save_cookiePath() {
    Scope.Flash flash = new Scope.Flash();
    flash.put("foo", "bar");
    when(signer.sign(anyString())).thenReturn("SIGNATURE");

    store.save(flash, request, response);
    assertThat(response.cookies.get("PLAY_FLASH").path).isEqualTo("/");

    Play.configuration.setProperty(ContextPath.SETTING, "/myapp/v2");
    store.save(flash, request, response);
    assertThat(response.cookies.get("PLAY_FLASH").path).isEqualTo("/myapp/v2");
  }

  @Test
  public void flash_save_addsSignatureToCookieValue() {
    Scope.Flash flash = new Scope.Flash();
    flash.put("foo", "bar");
    when(signer.sign(anyString())).thenReturn("SIGNATURE");

    store.save(flash, request, response);

    assertThat(response.cookies).containsKeys("PLAY_FLASH");
    String cookie = response.cookies.get("PLAY_FLASH").value;
    assertThat(cookie).isEqualTo("SIGNATURE-Zm9vPWJhcg==");
    assertThat(new String(Base64.decodeBase64(cookie.replace("SIGNATURE-", "")), UTF_8))
        .isEqualTo("foo=bar");
    verify(signer).sign("Zm9vPWJhcg==");
  }

  @Test
  public void flash_restore() {
    request.cookies.put("PLAY_FLASH", new Http.Cookie("PLAY_FLASH", "SIGNATURE-Zm9vPWJhcg=="));
    when(signer.isValid(anyString(), anyString())).thenReturn(true);

    Scope.Flash flash = store.restore(request);

    assertThat(flash.get("foo")).isEqualTo("bar");
    verify(signer).isValid("SIGNATURE", "Zm9vPWJhcg==");
  }

  @Test
  public void flash_restore_checksSignature_failure() {
    request.cookies.put("PLAY_FLASH", new Http.Cookie("PLAY_FLASH", "SIGNATURE-Zm9vPWJhcg=="));
    when(signer.isValid(anyString(), anyString())).thenReturn(false);

    assertThatThrownBy(() -> store.restore(request))
        .isInstanceOf(Forbidden.class)
        .hasMessage("Invalid flash cookie signature");

    verify(signer).isValid("SIGNATURE", "Zm9vPWJhcg==");
  }

  @Test
  public void flash_restore_oldFormatCookie_thows_Forbidden() {
    request.cookies.put("PLAY_FLASH", new Http.Cookie("PLAY_FLASH", "Zm9vPWJhcg=="));

    assertThatThrownBy(() -> store.restore(request))
        .isInstanceOf(Forbidden.class)
        .hasMessage("Flash cookie without signature");

    verifyNoMoreInteractions(signer);
  }
}
