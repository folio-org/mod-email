package org.folio.services;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.mockito.quality.Strictness.STRICT_STUBS;

import io.vertx.core.Future;
import io.vertx.ext.unit.TestContext;
import io.vertx.ext.unit.junit.VertxUnitRunner;
import io.vertx.sqlclient.Row;
import io.vertx.sqlclient.RowSet;
import java.util.List;
import org.folio.exceptions.EmailConfigurationNotFoundException;
import org.folio.rest.jaxrs.model.SmtpConfiguration;
import org.folio.rest.persist.Criteria.Criterion;
import org.folio.rest.persist.interfaces.Results;
import java.util.UUID;
import org.folio.rest.persist.Conn;
import org.junit.Assert;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnit;
import org.mockito.junit.MockitoRule;

@RunWith(VertxUnitRunner.class)
public class SmtpConfigurationServiceTest {

  @InjectMocks private SmtpConfigurationService smtpConfigurationService;
  @Mock private Conn conn;
  @Mock private RowSet<Row> rowSet;

  @Rule public MockitoRule mockitoRule = MockitoJUnit.rule().strictness(STRICT_STUBS);

  @Test
  public void deleteSmtpConfiguration_positive(TestContext context) {
    var id = UUID.randomUUID().toString();

    when(conn.delete("smtp_configuration", id)).thenReturn(Future.succeededFuture(rowSet));
    when(rowSet.rowCount()).thenReturn(1);

    smtpConfigurationService.deleteSmtpConfiguration(conn, id)
      .onComplete(context.asyncAssertSuccess(Assert::assertTrue));
  }

  @Test
  public void deleteSmtpConfiguration_positive_zeroRowsDeleted(TestContext context) {
    var id = UUID.randomUUID().toString();

    when(conn.delete("smtp_configuration", id)).thenReturn(Future.succeededFuture(rowSet));
    when(rowSet.rowCount()).thenReturn(0);

    smtpConfigurationService.deleteSmtpConfiguration(conn, id)
      .onComplete(context.asyncAssertSuccess(Assert::assertFalse));
  }

  @Test
  public void getSmtpConfiguration_noRows_failsWithEmailConfigurationNotFound(TestContext context) {
    var results = new Results<SmtpConfiguration>();
    results.setResults(List.of());
    when(conn.get(eq("smtp_configuration"), eq(SmtpConfiguration.class), any(Criterion.class)))
      .thenReturn(Future.succeededFuture(results));

    smtpConfigurationService.getSmtpConfiguration(conn)
      .onComplete(context.asyncAssertFailure(cause ->
        Assert.assertEquals(EmailConfigurationNotFoundException.class, cause.getClass())));
  }
}
