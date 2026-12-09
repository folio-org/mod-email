package org.folio.util;

import static org.folio.services.MailSettingsService.SMTP_CONFIG_KEY;

import io.vertx.core.json.JsonObject;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.folio.rest.jaxrs.model.Setting;
import org.folio.rest.jaxrs.model.SettingSummary;
import org.folio.rest.jaxrs.model.SmtpConfiguration;
import org.folio.rest.jaxrs.model.SmtpConfigurationSummary;

/**
 * Converts stored settings into the public summaries returned by the collection GETs
 * ({@code GET /email/settings}, {@code GET /smtp-configuration}).
 *
 * <p>The summary schemas are an allowlist: only the fields copied here are returned. The SMTP
 * server connection settings and credentials stay available through the item GETs only.</p>
 */
public final class SettingSummaryMapper {

  private static final Logger log = LogManager.getLogger(SettingSummaryMapper.class);

  private SettingSummaryMapper() {
    throw new IllegalStateException("Utility class cannot be initialized");
  }

  /**
   * Builds the summary of a setting. The value is converted only for the key
   * {@code smtp-configuration}; for any other key, or a stored value that cannot be converted,
   * the summary has no value (fail-closed).
   */
  public static SettingSummary toSettingSummary(Setting setting) {
    var summary = new SettingSummary()
      .withId(setting.getId())
      .withScope(setting.getScope() == null ? null
        : SettingSummary.Scope.fromValue(setting.getScope().value()))
      .withKey(setting.getKey())
      .withVersion(setting.getVersion())
      .withMetadata(setting.getMetadata());

    if (!SMTP_CONFIG_KEY.equals(setting.getKey())) {
      log.debug("toSettingSummary:: no summary for key {}, value omitted", setting::getKey);
      return summary;
    }

    try {
      var smtpConfiguration = JsonObject.mapFrom(setting.getValue()).mapTo(SmtpConfiguration.class);
      return summary.withValue(toSmtpConfigurationSummary(smtpConfiguration));
    } catch (RuntimeException e) {
      // never log the value itself: it contains the SMTP credentials
      log.warn("toSettingSummary:: value of setting {} cannot be converted, value omitted: {}",
        setting::getId, e::getClass);
      return summary;
    }
  }

  /**
   * Copies the sender side of an SMTP configuration: {@code id}, {@code from},
   * {@code identities}, {@code emailHeaders} and {@code metadata}.
   */
  public static SmtpConfigurationSummary toSmtpConfigurationSummary(
    SmtpConfiguration smtpConfiguration) {

    return new SmtpConfigurationSummary()
      .withId(smtpConfiguration.getId())
      .withFrom(smtpConfiguration.getFrom())
      .withIdentities(smtpConfiguration.getIdentities())
      .withEmailHeaders(smtpConfiguration.getEmailHeaders())
      .withMetadata(smtpConfiguration.getMetadata());
  }
}
