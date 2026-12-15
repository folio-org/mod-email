package org.folio.services;

import static io.vertx.core.Future.failedFuture;
import static org.folio.util.LogUtil.headersAsString;

import io.vertx.core.Future;
import io.vertx.core.Vertx;
import java.util.Map;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.folio.domain.ChannelConfiguration;
import org.folio.domain.EmailConfiguration;
import org.folio.exceptions.ConfigurationException;
import org.folio.exceptions.EmailConfigurationNotFoundException;
import org.folio.rest.jaxrs.model.DeliveryChannel;
import org.folio.rest.persist.PostgresClient;

/**
 * Resolves the active delivery channel of the tenant and the configuration of that channel.
 *
 * <p>A missing {@code delivery-channel} setting means SMTP. The SMTP configuration is resolved by
 * {@link SmtpConfigurationProvider} (including its migrations). When SES is selected, the
 * {@code ses-configuration} setting is mandatory; there is never a fallback to SMTP.
 */
public class EmailConfigurationProvider {

  static final String SES_CONFIGURATION_NOT_FOUND =
    "SES delivery channel is selected but 'ses-configuration' setting is not found";

  private static final Logger log = LogManager.getLogger(EmailConfigurationProvider.class);

  private final MailSettingsService mailSettingsService;
  private final PostgresClient postgresClient;
  private final SmtpConfigurationProvider smtpConfigurationProvider;

  public EmailConfigurationProvider(Vertx vertx, MailSettingsService mailSettingsService,
    PostgresClient postgresClient) {

    this(mailSettingsService, postgresClient,
      new SmtpConfigurationProvider(vertx, mailSettingsService, postgresClient));
  }

  EmailConfigurationProvider(MailSettingsService mailSettingsService,
    PostgresClient postgresClient, SmtpConfigurationProvider smtpConfigurationProvider) {
    this.mailSettingsService = mailSettingsService;
    this.postgresClient = postgresClient;
    this.smtpConfigurationProvider = smtpConfigurationProvider;
  }

  /**
   * Looks up the active channel and its configuration.
   *
   * @param okapiHeaders Okapi request headers (needed for the SMTP migration from mod-configuration)
   * @return the channel configuration; fails with a plain {@link ConfigurationException} when SES is
   *   selected without {@code ses-configuration}
   */
  public Future<ChannelConfiguration> lookup(Map<String, String> okapiHeaders) {
    log.debug("lookup:: parameters requestHeaders: {}", () -> headersAsString(okapiHeaders));

    return postgresClient.withConn(mailSettingsService::getDeliveryChannelSetting)
      .compose(channel -> lookupConfiguration(channel, okapiHeaders))
      .onSuccess(result -> log.debug("lookup:: channel: {}", result::channel));
  }

  private Future<ChannelConfiguration> lookupConfiguration(DeliveryChannel.Channel channel,
    Map<String, String> okapiHeaders) {

    return switch (channel) {
      case SMTP -> smtpConfigurationProvider.lookup(okapiHeaders)
        .map(config -> new ChannelConfiguration(channel, config));
      case SES -> postgresClient.withConn(conn -> mailSettingsService.getConfigSetting(conn, channel))
        .recover(EmailConfigurationProvider::mapSesNotFound)
        .map(config -> new ChannelConfiguration(channel, config));
    };
  }

  private static Future<EmailConfiguration> mapSesNotFound(Throwable t) {
    if (t instanceof EmailConfigurationNotFoundException) {
      log.warn("lookup:: {}", SES_CONFIGURATION_NOT_FOUND);
      return failedFuture(new ConfigurationException(SES_CONFIGURATION_NOT_FOUND));
    }
    return failedFuture(t);
  }
}
