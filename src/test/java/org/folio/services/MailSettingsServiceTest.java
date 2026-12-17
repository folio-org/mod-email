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
import java.util.List;
import java.util.Map;
import org.folio.exceptions.EmailConfigurationNotFoundException;
import org.folio.rest.jaxrs.model.DeliveryChannel;
import org.folio.rest.jaxrs.model.SesConfiguration;
import org.folio.rest.jaxrs.model.Setting;
import org.folio.rest.jaxrs.model.SmtpConfiguration;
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
  public void getSetting_smtp_returnsSmtpConfiguration(TestContext context) {
    stubSettings(List.of(setting("smtp-configuration", Map.of("host", "smtp.folio.org", "port", 25))));

    service.getSetting(conn, DeliveryChannel.Channel.SMTP)
      .onComplete(context.asyncAssertSuccess(config -> {
        assertTrue(config instanceof SmtpConfiguration);
        assertEquals("smtp.folio.org", ((SmtpConfiguration) config).getHost());
      }));
  }

  @Test
  public void getSetting_ses_returnsSesConfiguration(TestContext context) {
    stubSettings(List.of(setting("ses-configuration", Map.of("region", "eu-central-1"))));

    service.getSetting(conn, DeliveryChannel.Channel.SES)
      .onComplete(context.asyncAssertSuccess(config -> {
        assertTrue(config instanceof SesConfiguration);
        assertEquals("eu-central-1", ((SesConfiguration) config).getRegion());
      }));
  }

  @Test
  public void getSetting_ses_usesSesKey(TestContext context) {
    stubSettings(List.of(setting("ses-configuration", Map.of())));

    service.getSetting(conn, DeliveryChannel.Channel.SES)
      .onComplete(context.asyncAssertSuccess(config -> {
        var captor = ArgumentCaptor.forClass(Criterion.class);
        verify(conn).get(eq("settings"), eq(Setting.class), captor.capture());
        assertTrue(captor.getValue().toString().contains("ses-configuration"));
      }));
  }

  @Test
  public void getSetting_smtpMissing_failsWithNotFound(TestContext context) {
    stubSettings(List.of());

    service.getSetting(conn, DeliveryChannel.Channel.SMTP)
      .onComplete(context.asyncAssertFailure(cause ->
        assertEquals(EmailConfigurationNotFoundException.class, cause.getClass())));
  }

  @Test
  public void getSetting_sesMissing_failsWithNotFound(TestContext context) {
    stubSettings(List.of());

    service.getSetting(conn, DeliveryChannel.Channel.SES)
      .onComplete(context.asyncAssertFailure(cause -> {
        assertEquals(EmailConfigurationNotFoundException.class, cause.getClass());
        assertEquals("Email configuration not found", cause.getMessage());
      }));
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
