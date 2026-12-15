package org.folio.services;

import static io.vertx.core.Future.failedFuture;
import static io.vertx.core.Future.succeededFuture;
import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.quality.Strictness.STRICT_STUBS;

import io.vertx.core.Future;
import io.vertx.ext.unit.TestContext;
import io.vertx.ext.unit.junit.VertxUnitRunner;
import java.util.Map;
import java.util.function.Function;
import org.folio.domain.ChannelConfiguration;
import org.folio.exceptions.ConfigurationException;
import org.folio.exceptions.EmailConfigurationNotFoundException;
import org.folio.rest.jaxrs.model.DeliveryChannel;
import org.folio.rest.jaxrs.model.SesConfiguration;
import org.folio.rest.jaxrs.model.SmtpConfiguration;
import org.folio.rest.persist.Conn;
import org.folio.rest.persist.PostgresClient;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.invocation.InvocationOnMock;
import org.mockito.junit.MockitoJUnit;
import org.mockito.junit.MockitoRule;

@RunWith(VertxUnitRunner.class)
public class EmailConfigurationProviderTest {

  private static final Map<String, String> HEADERS = Map.of("x-okapi-tenant", "diku");

  @Rule public MockitoRule mockitoRule = MockitoJUnit.rule().strictness(STRICT_STUBS);

  private EmailConfigurationProvider provider;
  @Mock private Conn conn;
  @Mock private PostgresClient postgresClient;
  @Mock private MailSettingsService settingsService;
  @Mock private SmtpConfigurationProvider smtpProvider;

  @Before
  public void setUp() {
    provider = new EmailConfigurationProvider(settingsService, postgresClient, smtpProvider);
    when(postgresClient.withConn(any())).then(this::withConnHandler);
  }

  @Test
  public void lookup_noChannelSetting_usesSmtpProvider(TestContext context) {
    var smtp = new SmtpConfiguration().withHost("localhost");
    when(settingsService.getDeliveryChannelSetting(conn))
      .thenReturn(succeededFuture(DeliveryChannel.Channel.SMTP));
    when(smtpProvider.lookup(HEADERS)).thenReturn(succeededFuture(smtp));

    provider.lookup(HEADERS).onComplete(context.asyncAssertSuccess(
      result -> assertEquals(new ChannelConfiguration(DeliveryChannel.Channel.SMTP, smtp), result)));

    verify(smtpProvider).lookup(HEADERS);
  }

  @Test
  public void lookup_smtpLookupFails_isPropagatedUnchanged(TestContext context) {
    var failure = new ConfigurationException("SMTP is not configured");
    when(settingsService.getDeliveryChannelSetting(conn))
      .thenReturn(succeededFuture(DeliveryChannel.Channel.SMTP));
    when(smtpProvider.lookup(HEADERS)).thenReturn(failedFuture(failure));

    provider.lookup(HEADERS).onComplete(context.asyncAssertFailure(cause ->
      assertEquals(failure, cause)));

    verify(settingsService, never()).getConfigSetting(any(), any());
  }

  @Test
  public void lookup_ses_returnsSesConfiguration(TestContext context) {
    var ses = new SesConfiguration().withRegion("us-east-1");
    when(settingsService.getDeliveryChannelSetting(conn))
      .thenReturn(succeededFuture(DeliveryChannel.Channel.SES));
    when(settingsService.getConfigSetting(conn, DeliveryChannel.Channel.SES)).thenReturn(succeededFuture(ses));

    provider.lookup(HEADERS).onComplete(context.asyncAssertSuccess(
      result -> assertEquals(new ChannelConfiguration(DeliveryChannel.Channel.SES, ses), result)));

    verifyNoInteractions(smtpProvider);
  }

  @Test
  public void lookup_sesWithoutConfiguration_failsWithPlainConfigurationException(TestContext context) {
    when(settingsService.getDeliveryChannelSetting(conn))
      .thenReturn(succeededFuture(DeliveryChannel.Channel.SES));
    when(settingsService.getConfigSetting(conn, DeliveryChannel.Channel.SES))
      .thenReturn(failedFuture(new EmailConfigurationNotFoundException()));

    provider.lookup(HEADERS).onComplete(context.asyncAssertFailure(cause -> {
      assertEquals(ConfigurationException.class, cause.getClass());
      assertEquals("SES delivery channel is selected but 'ses-configuration' setting is not found",
        cause.getMessage());
    }));

    verifyNoInteractions(smtpProvider);
  }

  @Test
  public void lookup_sesOtherFailure_isPropagatedUnchanged(TestContext context) {
    var failure = new IllegalStateException("db down");
    when(settingsService.getDeliveryChannelSetting(conn))
      .thenReturn(succeededFuture(DeliveryChannel.Channel.SES));
    when(settingsService.getConfigSetting(conn, DeliveryChannel.Channel.SES)).thenReturn(failedFuture(failure));

    provider.lookup(HEADERS).onComplete(context.asyncAssertFailure(cause ->
      assertEquals(failure, cause)));

    verifyNoInteractions(smtpProvider);
  }

  @Test
  public void lookup_channelReadFails_doesNotFallBackToSmtp(TestContext context) {
    var failure = new IllegalStateException("db down");
    when(settingsService.getDeliveryChannelSetting(conn)).thenReturn(failedFuture(failure));

    provider.lookup(HEADERS).onComplete(context.asyncAssertFailure(cause ->
      assertEquals(failure, cause)));

    verifyNoInteractions(smtpProvider);
  }

  private Future<?> withConnHandler(InvocationOnMock inv) {
    var handler = inv.<Function<Conn, Future<?>>>getArgument(0);
    return handler.apply(conn);
  }
}
