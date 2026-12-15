package org.folio.services;

import java.util.Map;
import java.util.UUID;

import org.apache.commons.lang3.ObjectUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.folio.domain.EmailConfiguration;
import org.folio.exceptions.EmailConfigurationNotFoundException;
import org.folio.rest.jaxrs.model.DeliveryChannel;
import org.folio.rest.jaxrs.model.SesConfiguration;
import org.folio.rest.jaxrs.model.Setting;
import org.folio.rest.jaxrs.model.SmtpConfiguration;
import org.folio.rest.persist.Conn;
import org.folio.rest.persist.Criteria.Criteria;
import org.folio.rest.persist.Criteria.Criterion;
import org.folio.rest.persist.Criteria.Limit;
import org.folio.rest.persist.interfaces.Results;

import io.vertx.core.Future;
import io.vertx.core.json.JsonObject;

public class MailSettingsService {

  private static final Logger log = LogManager.getLogger(MailSettingsService.class);
  private static final DeliveryChannel.Channel DEFAULT_DELIVERY_CHANNEL = DeliveryChannel.Channel.SMTP;
  public static final String SETTINGS_TABLE = "settings";
  public static final String SMTP_CONFIG_KEY = "smtp-configuration";
  public static final String SES_CONFIG_KEY = "ses-configuration";
  public static final String DELIVERY_CHANNEL_KEY = "delivery-channel";

  public Future<SmtpConfiguration> getSmtpConfigSetting(Conn conn) {
    return findConfiguration(conn, SMTP_CONFIG_KEY, SmtpConfiguration.class);
  }

  private Future<SesConfiguration> getSesConfigSetting(Conn conn) {
    return findConfiguration(conn, SES_CONFIG_KEY, SesConfiguration.class);
  }

  private <T extends EmailConfiguration> Future<T> findConfiguration(Conn conn, String key,
    Class<T> type) {

    log.info("findConfiguration:: key={}, type={}",  key, type.getSimpleName());

    return findSettingsByKey(conn, key)
      .map(results -> extractConfiguration(results, type))
      .onSuccess(c -> log.debug("findConfiguration:: configuration found"))
      .onFailure(e -> log.error("findConfiguration:: failed to find configuration", e));
  }

  private static <T extends EmailConfiguration> T extractConfiguration(Results<Setting> results,
    Class<T> configType) {

    return results.getResults()
      .stream()
      .findFirst()
      .map(Setting::getValue)
      .map(JsonObject::mapFrom)
      .map(json -> json.mapTo(configType))
      .orElseThrow(EmailConfigurationNotFoundException::new);
  }

  /**
   * Reads the selected delivery channel.
   *
   * @return the configured channel, or {@link DeliveryChannel.Channel#SMTP} when the setting is absent
   */
  public Future<DeliveryChannel.Channel> getDeliveryChannelSetting(Conn conn) {
    log.debug("getDeliveryChannelSetting::");
    return findSettingsByKey(conn, DELIVERY_CHANNEL_KEY)
      .map(MailSettingsService::extractDeliveryChannel)
      .onSuccess(channel -> log.debug("getDeliveryChannelSetting:: channel: {}", channel))
      .onFailure(err -> log.debug("getDeliveryChannelSetting:: failed", err));
  }

  private static DeliveryChannel.Channel extractDeliveryChannel(Results<Setting> results) {
    if (results.getResults().isEmpty()) {
      return DEFAULT_DELIVERY_CHANNEL;
    }

    return JsonObject.mapFrom(results.getResults().getFirst().getValue())
      .mapTo(DeliveryChannel.class)
      .getChannel();
  }

  /**
   * Reads the configuration setting of the given channel. No SMTP migrations or fallbacks are applied.
   *
   * @return the channel configuration, or a failed future with {@link EmailConfigurationNotFoundException}
   *   when the setting is missing
   */
  public Future<EmailConfiguration> getConfigSetting(Conn conn, DeliveryChannel.Channel channel) {
    log.debug("getConfigSetting:: channel: {}", channel);
    return switch (channel) {
      case SMTP -> getSmtpConfigSetting(conn).map(EmailConfiguration.class::cast);
      case SES -> getSesConfigSetting(conn).map(EmailConfiguration.class::cast);
    };
  }

  /**
   * Reads the selected delivery channel and then that channel's configuration. No SMTP migrations
   * or fallbacks are applied.
   *
   * @return the active channel configuration, or a failed future when the setting is missing
   */
  public Future<EmailConfiguration> getActiveConfigSetting(Conn conn) {
    log.debug("getActiveConfigSetting::");
    return getDeliveryChannelSetting(conn)
      .compose(channel -> getConfigSetting(conn, channel));
  }

  public Future<SmtpConfiguration> createSmtpConfigSetting(Conn conn, SmtpConfiguration config) {
    log.debug("createSmtpConfigSetting:: creating setting");
    var id = ObjectUtils.defaultIfNull(config.getId(), UUID.randomUUID().toString());
    var settingValue = JsonObject.mapFrom(config).mapTo(Map.class);
    settingValue.remove("id");

    var setting = new Setting()
      .withId(id)
      .withKey(SMTP_CONFIG_KEY)
      .withScope(Setting.Scope.MOD_EMAIL)
      .withValue(settingValue);

    return conn
      .save(SETTINGS_TABLE, id, setting)
      .onSuccess(entityId -> log.debug("createSmtpConfigSetting:: parameter id: {}", entityId))
      .compose(entityId -> getSmtpConfigSetting(conn));
  }

  private static Future<Results<Setting>> findSettingsByKey(Conn conn, String key) {
    var searchCriteria = new Criteria()
      .addField("'key'")
      .setOperation("=")
      .setVal(key);

    var criterion = new Criterion()
      .addCriterion(searchCriteria)
      .setLimit(new Limit(1));

    return conn.get(SETTINGS_TABLE, Setting.class, criterion);
  }

}
