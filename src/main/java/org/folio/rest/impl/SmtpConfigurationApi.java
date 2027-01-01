package org.folio.rest.impl;

import static org.folio.util.LogUtil.headersAsString;

import java.util.Map;

import javax.ws.rs.core.Response;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.folio.rest.jaxrs.model.SmtpConfiguration;
import org.folio.rest.jaxrs.model.SmtpConfigurations;
import org.folio.rest.persist.PgUtil;
import org.folio.util.CollectionQueryUtil;
import org.folio.util.SettingSummaryMapper;

import io.vertx.core.AsyncResult;
import io.vertx.core.Context;
import io.vertx.core.Handler;

public class SmtpConfigurationApi implements org.folio.rest.jaxrs.resource.SmtpConfiguration {
  public static final String SMTP_CONFIGURATION_TABLE_NAME = "smtp_configuration";
  private static final Logger log = LogManager.getLogger(SmtpConfigurationApi.class);

  @Override
  public void getSmtpConfiguration(int offset, int limit, String query, String lang,
    Map<String, String> okapiHeaders, Handler<AsyncResult<Response>> asyncResultHandler,
    Context vertxContext) {

    log.debug("getSmtpConfiguration:: parameters offset: {}, limit: {}, query: {}, lang: {}, " +
        "okapiHeaders: {}", () -> offset, () -> limit, () -> query, () -> lang,
      () -> headersAsString(okapiHeaders));

    // returns summaries only, without the SMTP server connection settings and credentials
    CollectionQueryUtil.getAndMap(SMTP_CONFIGURATION_TABLE_NAME, SmtpConfiguration.class, query,
      offset, limit, okapiHeaders, vertxContext,
      (configurations, totalRecords) -> GetSmtpConfigurationResponse.respond200WithApplicationJson(
        new SmtpConfigurations()
          .withSmtpConfigurations(configurations.stream()
            .map(SettingSummaryMapper::toSmtpConfigurationSummary)
            .toList())
          .withTotalRecords(totalRecords)),
      GetSmtpConfigurationResponse::respond400WithTextPlain,
      GetSmtpConfigurationResponse::respond500WithTextPlain)
      .onComplete(asyncResultHandler);
  }

  @Override
  public void postSmtpConfiguration(String lang, SmtpConfiguration entity,
    Map<String, String> okapiHeaders, Handler<AsyncResult<Response>> asyncResultHandler,
    Context vertxContext) {

    log.debug("postSmtpConfiguration:: parameters lang: {}, entity provided, okapiHeaders: {}",
      () -> lang, () -> headersAsString(okapiHeaders));

    PgUtil.post(SMTP_CONFIGURATION_TABLE_NAME, entity, okapiHeaders, vertxContext,
      PostSmtpConfigurationResponse.class)
      .onComplete(asyncResultHandler);
  }

  @Override
  public void getSmtpConfigurationBySmtpConfigurationId(String smtpConfigurationId, String lang,
    Map<String, String> okapiHeaders, Handler<AsyncResult<Response>> asyncResultHandler,
    Context vertxContext) {

    log.debug("getSmtpConfigurationBySmtpConfigurationId:: parameters smtpConfigurationId: {}, " +
        "lang: {}, okapiHeaders: {}", () -> smtpConfigurationId, () -> lang,
      () -> headersAsString(okapiHeaders));

    PgUtil.getById(SMTP_CONFIGURATION_TABLE_NAME, SmtpConfiguration.class,
      smtpConfigurationId, okapiHeaders, vertxContext,
      GetSmtpConfigurationBySmtpConfigurationIdResponse.class).onComplete(asyncResultHandler);
  }

  @Override
  public void putSmtpConfigurationBySmtpConfigurationId(String smtpConfigurationId, String lang,
    SmtpConfiguration entity, Map<String, String> okapiHeaders,
    Handler<AsyncResult<Response>> asyncResultHandler, Context vertxContext) {

    log.debug("putSmtpConfigurationBySmtpConfigurationId:: parameters smtpConfigurationId: {}, " +
      "lang: {}, entity provided, okapiHeaders: {}", () -> smtpConfigurationId, () -> lang,
      () -> headersAsString(okapiHeaders));

    PgUtil.put(SMTP_CONFIGURATION_TABLE_NAME, entity, smtpConfigurationId, okapiHeaders,
      vertxContext, PutSmtpConfigurationBySmtpConfigurationIdResponse.class)
      .onComplete(asyncResultHandler);
  }

  @Override
  public void deleteSmtpConfigurationBySmtpConfigurationId(String smtpConfigurationId, String lang,
    Map<String, String> okapiHeaders, Handler<AsyncResult<Response>> asyncResultHandler,
    Context vertxContext) {

    log.debug("deleteSmtpConfigurationBySmtpConfigurationId:: parameters smtpConfigurationId: {}, " +
      "lang: {}, okapiHeaders: {}", () -> smtpConfigurationId, () -> lang, 
      () -> headersAsString(okapiHeaders));

    PgUtil.deleteById(SMTP_CONFIGURATION_TABLE_NAME, smtpConfigurationId, okapiHeaders,
      vertxContext, DeleteSmtpConfigurationBySmtpConfigurationIdResponse.class)
      .onComplete(asyncResultHandler);
  }
}
