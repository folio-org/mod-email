package org.folio.services;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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
    return findSettingOrThrow(conn, SMTP_CONFIG_KEY, SmtpConfiguration.class);
  }

  public Future<SesConfiguration> getSesConfigSetting(Conn conn) {
    return findSettingOrThrow(conn, SES_CONFIG_KEY, SesConfiguration.class);
  }

  public Future<DeliveryChannel.Channel> getDeliveryChannelSetting(Conn conn) {
    return findSetting(conn, DELIVERY_CHANNEL_KEY, DeliveryChannel.class)
      .map(channel -> channel.map(DeliveryChannel::getChannel).orElse(DEFAULT_DELIVERY_CHANNEL));
  }

  public Future<EmailConfiguration> getSetting(Conn conn, DeliveryChannel.Channel channel) {
    log.debug("getSetting:: channel: {}", channel);
    return switch (channel) {
      case SMTP -> getSmtpConfigSetting(conn).map(EmailConfiguration.class::cast);
      case SES -> getSesConfigSetting(conn).map(EmailConfiguration.class::cast);
    };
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

  private <T> Future<T> findSettingOrThrow(Conn conn, String key, Class<T> valueType) {
    return findSetting(conn, key, valueType)
      .map(setting -> setting.orElseThrow(EmailConfigurationNotFoundException::new));
  }

  private static <T> Future<Optional<T>> findSetting(Conn conn, String key, Class<T> valueType) {
    log.debug("findSetting:: key={}, valueType={}", key, valueType.getSimpleName());

    return findSettings(conn, key, 1)
      .map(settings -> extractFirst(settings, valueType));
  }

  private static Future<List<Setting>> findSettings(Conn conn, String key, int limit) {
    log.debug("findSettings:: key={}, limit={}", key, limit);

    var searchCriteria = new Criteria()
      .addField("'key'")
      .setOperation("=")
      .setVal(key);

    var criterion = new Criterion()
      .addCriterion(searchCriteria)
      .setLimit(new Limit(limit));

    return conn.get(SETTINGS_TABLE, Setting.class, criterion)
      .map(Results::getResults)
      .onSuccess(settings -> log.info("findSettings:: settings found: {}", settings.size()))
      .onFailure(t -> log.error("findSettings:: failed to find settings", t));
  }

  private static <T> Optional<T> extractFirst(Collection<Setting> settings, Class<T> valueType) {
    return settings.stream().findFirst()
      .map(Setting::getValue)
      .map(JsonObject::mapFrom)
      .map(json -> json.mapTo(valueType));
  }

}
