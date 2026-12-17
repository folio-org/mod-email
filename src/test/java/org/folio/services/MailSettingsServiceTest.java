package org.folio.services;

import static io.vertx.core.Future.failedFuture;
import static io.vertx.core.Future.succeededFuture;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.quality.Strictness.STRICT_STUBS;

import io.vertx.core.json.JsonObject;
import io.vertx.ext.unit.TestContext;
import io.vertx.ext.unit.junit.VertxUnitRunner;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.folio.exceptions.EmailConfigurationNotFoundException;
import org.folio.exceptions.SmtpConfigurationException;
import org.folio.rest.jaxrs.model.DeliveryChannel;
import org.folio.rest.jaxrs.model.Setting;
import org.folio.rest.persist.Conn;
import org.folio.rest.persist.Criteria.Criterion;
import org.folio.rest.persist.interfaces.Results;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnit;
import org.mockito.junit.MockitoRule;

@RunWith(VertxUnitRunner.class)
public class MailSettingsServiceTest {

  @Rule public MockitoRule mockitoRule = MockitoJUnit.rule().strictness(STRICT_STUBS);

  @Mock private Conn conn;

  private MailSettingsService service;

  @Before
  public void setUp() {
    service = new MailSettingsService();
  }

  @Test
  public void getDeliveryChannelSetting_noSetting_defaultsToSmtp(TestContext context) {
    stubSettings(List.of());

    service.getDeliveryChannelSetting(conn)
      .onComplete(context.asyncAssertSuccess(channel ->
        assertEquals(DeliveryChannel.Channel.SMTP, channel)));
  }

  @Test
  public void getDeliveryChannelSetting_ses_returnsSes(TestContext context) {
    stubSettings(List.of(setting("delivery-channel", Map.of("channel", "SES"))));

    service.getDeliveryChannelSetting(conn)
      .onComplete(context.asyncAssertSuccess(channel ->
        assertEquals(DeliveryChannel.Channel.SES, channel)));
  }

  @Test
  public void getDeliveryChannelSetting_smtp_returnsSmtp(TestContext context) {
    stubSettings(List.of(setting("delivery-channel", Map.of("channel", "SMTP"))));

    service.getDeliveryChannelSetting(conn)
      .onComplete(context.asyncAssertSuccess(channel ->
        assertEquals(DeliveryChannel.Channel.SMTP, channel)));
  }

  @Test
  public void getDeliveryChannelSetting_readFails_isPropagated(TestContext context) {
    var failure = new IllegalStateException("db down");
    when(conn.get(eq("settings"), eq(Setting.class), any(Criterion.class)))
      .thenReturn(failedFuture(failure));

    service.getDeliveryChannelSetting(conn)
      .onComplete(context.asyncAssertFailure(cause -> assertEquals(failure, cause)));
  }

  @Test
  public void getDeliveryChannelSetting_corruptStoredChannel_failsInsteadOfDefaulting(TestContext context) {
    stubSettings(List.of(setting("delivery-channel", Map.of("channel", "PIGEON"))));

    service.getDeliveryChannelSetting(conn)
      .onComplete(context.asyncAssertFailure(cause ->
        assertTrue(cause instanceof IllegalArgumentException)));
  }

  @Test
  public void getDeliveryChannelSetting_searchesByKey(TestContext context) {
    stubSettings(List.of());

    service.getDeliveryChannelSetting(conn)
      .onComplete(context.asyncAssertSuccess(channel -> {
        var captor = ArgumentCaptor.forClass(Criterion.class);
        verify(conn).get(eq("settings"), eq(Setting.class), captor.capture());
        assertTrue(captor.getValue().toString().contains("delivery-channel"));
      }));
  }

  @Test
  public void getSesConfigSetting_returnsSesConfiguration(TestContext context) {
    stubSettings(List.of(setting("ses-configuration", Map.of("region", "eu-central-1"))));

    service.getSesConfigSetting(conn)
      .onComplete(context.asyncAssertSuccess(config ->
        assertEquals("eu-central-1", config.getRegion())));
  }

  @Test
  public void getSesConfigSetting_usesSesKey(TestContext context) {
    stubSettings(List.of(setting("ses-configuration", Map.of())));

    service.getSesConfigSetting(conn)
      .onComplete(context.asyncAssertSuccess(config -> {
        var captor = ArgumentCaptor.forClass(Criterion.class);
        verify(conn).get(eq("settings"), eq(Setting.class), captor.capture());
        assertTrue(captor.getValue().toString().contains("ses-configuration"));
      }));
  }

  @Test
  public void getSmtpConfigSetting_missing_failsWithNotFound(TestContext context) {
    stubSettings(List.of());

    service.getSmtpConfigSetting(conn)
      .onComplete(context.asyncAssertFailure(cause ->
        assertEquals(EmailConfigurationNotFoundException.class, cause.getClass())));
  }

  @Test
  public void getSesConfigSetting_missing_failsWithNotFound(TestContext context) {
    stubSettings(List.of());

    service.getSesConfigSetting(conn)
      .onComplete(context.asyncAssertFailure(cause -> {
        assertEquals(EmailConfigurationNotFoundException.class, cause.getClass());
        assertEquals("Email configuration not found", cause.getMessage());
      }));
  }

  @Test
  public void getSmtpConfigSetting_blankHost_failsWithSmtpConfigurationException(TestContext context) {
    stubSettings(List.of(setting("smtp-configuration", validSmtp("host", " "))));

    service.getSmtpConfigSetting(conn)
      .onComplete(context.asyncAssertFailure(cause ->
        assertEquals(SmtpConfigurationException.class, cause.getClass())));
  }

  @Test
  public void getSmtpConfigSetting_blankUsername_failsWithSmtpConfigurationException(TestContext context) {
    stubSettings(List.of(setting("smtp-configuration", validSmtp("username", ""))));

    service.getSmtpConfigSetting(conn)
      .onComplete(context.asyncAssertFailure(cause ->
        assertEquals(SmtpConfigurationException.class, cause.getClass())));
  }

  @Test
  public void getSmtpConfigSetting_blankPassword_failsWithSmtpConfigurationException(TestContext context) {
    stubSettings(List.of(setting("smtp-configuration", validSmtp("password", " "))));

    service.getSmtpConfigSetting(conn)
      .onComplete(context.asyncAssertFailure(cause ->
        assertEquals(SmtpConfigurationException.class, cause.getClass())));
  }

  @Test
  public void getSmtpConfigSetting_missingPort_failsWithSmtpConfigurationException(TestContext context) {
    var value = new HashMap<>(validSmtp("host", "smtp.folio.org"));
    value.remove("port");
    stubSettings(List.of(setting("smtp-configuration", value)));

    service.getSmtpConfigSetting(conn)
      .onComplete(context.asyncAssertFailure(cause ->
        assertEquals(SmtpConfigurationException.class, cause.getClass())));
  }

  @Test
  public void getSmtpConfigSetting_validSetting_isReturned(TestContext context) {
    stubSettings(List.of(setting("smtp-configuration", validSmtp("host", "smtp.folio.org"))));

    service.getSmtpConfigSetting(conn)
      .onComplete(context.asyncAssertSuccess(config ->
        assertEquals("smtp.folio.org", config.getHost())));
  }

  private static Map<String, Object> validSmtp(String key, Object value) {
    var map = new HashMap<String, Object>(Map.of(
      "host", "smtp.folio.org", "port", 25, "username", "user", "password", "secret"));
    map.put(key, value);
    return map;
  }

  private void stubSettings(List<Setting> settings) {
    when(conn.get(eq("settings"), eq(Setting.class), any(Criterion.class)))
      .thenReturn(succeededFuture(results(settings)));
  }

  private static Results<Setting> results(List<Setting> settings) {
    var results = new Results<Setting>();
    results.setResults(settings);
    return results;
  }

  private static Setting setting(String key, Map<String, Object> value) {
    return new Setting()
      .withKey(key)
      .withScope(Setting.Scope.MOD_EMAIL)
      .withValue(new JsonObject(value).mapTo(Map.class));
  }
}
