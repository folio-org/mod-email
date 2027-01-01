package org.folio.util;

import static io.vertx.core.Future.succeededFuture;

import io.vertx.core.Context;
import io.vertx.core.Future;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Function;
import javax.ws.rs.core.Response;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.folio.cql2pgjson.CQL2PgJSON;
import org.folio.rest.persist.PgExceptionUtil;
import org.folio.rest.persist.PgUtil;
import org.folio.rest.persist.cql.CQLWrapper;

/**
 * CQL collection GET whose response type differs from the stored entity type, for example a
 * collection of summaries. {@link PgUtil#get} cannot be used for that: it puts the stored
 * entities into the collection as they are.
 *
 * <p>Paging, {@code totalRecords} and error handling mirror {@link PgUtil#get}: a failed query
 * (for example invalid CQL) is answered with 400, any other error with 500.</p>
 */
public final class CollectionQueryUtil {

  private static final Logger log = LogManager.getLogger(CollectionQueryUtil.class);

  private CollectionQueryUtil() {
    throw new IllegalStateException("Utility class cannot be initialized");
  }

  @SuppressWarnings("java:S107") // Method has >7 parameters
  public static <T> Future<Response> getAndMap(String table, Class<T> clazz, String query,
    int offset, int limit, Map<String, String> okapiHeaders, Context context,
    BiFunction<List<T>, Integer, Response> respond200, Function<String, Response> respond400,
    Function<String, Response> respond500) {

    try {
      var cqlWrapper = new CQLWrapper(new CQL2PgJSON(table + ".jsonb"), query, limit, offset, "auto");
      return PgUtil.postgresClient(context, okapiHeaders)
        .get(table, clazz, cqlWrapper, cqlWrapper.hasReturnCount())
        .transform(reply -> {
          if (reply.failed()) {
            var message = PgExceptionUtil.badRequestMessage(reply.cause());
            if (message == null) {
              message = reply.cause().getMessage();
            }
            log.warn("getAndMap:: query on {} failed: {}", table, message);
            return succeededFuture(respond400.apply(message));
          }
          try {
            var results = reply.result();
            return succeededFuture(respond200.apply(results.getResults(),
              results.getResultInfo().getTotalRecords()));
          } catch (Exception e) {
            log.error("getAndMap:: failed to build the response for {}", table, e);
            return succeededFuture(respond500.apply(e.getMessage()));
          }
        });
    } catch (Exception e) {
      log.error("getAndMap:: failed to query {}", table, e);
      return succeededFuture(respond500.apply(e.getMessage()));
    }
  }
}
