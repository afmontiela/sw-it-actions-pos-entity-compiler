package org.poscompiler.liverflow.shared.core.port.out;

import java.util.Optional;

import org.poscompiler.liverflow.shared.core.model.PipelineItem;
import org.poscompiler.liverflow.shared.core.model.PipelineItemStatus;
import org.poscompiler.liverflow.shared.core.port.in.ItemListCriteria;
import org.poscompiler.liverflow.shared.core.port.in.PageOf;
import org.poscompiler.liverflow.ingestion.core.service.PipelineProjectionResult;

/**
 * Outbound port — persistence of {@link PipelineItem} aggregates. Fase 3 reemplaza el
 * stub {@code upsert(PipelineItem)} de Fase 1 por operaciones fine-grained que mapean 1:1
 * a las variants de {@link PipelineProjectionResult} usadas por las ramas del service.
 *
 * <p>El puerto encapsula el dedup de responses por {@code messageId} en una sola
 * operación {@code upsert} con filtro negativo ({@code responses.messageId NE X}) de modo
 * que Pub/Sub re-deliveries se absorben sin side effects. El boolean de
 * {@link #appendResponseIfAbsent} propaga la señal "mutó algo real" al service para que
 * no haga re-broadcast ni re-incremente counters.
 */
public interface PipelineItemRepositoryPort {

    /**
     * Look up an item by its {@code fileName} (Mongo {@code _id}; XML file name is unique
     * per run and short enough to use as a document key). Empty {@link Optional} when not
     * found.
     */
    Optional<PipelineItem> findById(String fileName);

    /**
     * Upsert an item from a parser-output projection result: seeds identity + empty
     * {@code responses[]} + {@code responseCount=0} on insert; sets the mutable fields
     * ({@code correlationId}, {@code entity}, {@code parsed}, {@code status},
     * {@code updatedAt}) always.
     *
     * <p>Return type is {@code void} because the service always broadcasts
     * {@code itemUpdated} after a parser output — there is no conditional branch here
     * (unlike {@link #appendResponseIfAbsent}, where dedup matters).
     */
    void upsertFromParserOutput(PipelineProjectionResult.ParserOutputResult result);

    /**
     * Atomic push of a new response, deduplicating by {@code response.messageId}. The
     * underlying Mongo update uses the filter {@code _id=fileName AND
     * responses.messageId NE X} so a Pub/Sub re-delivery (where the messageId is already
     * in the array) hits a doc that doesn't match the filter — upsert then neither
     * inserts a new doc nor modifies the existing one, and both counters stay unchanged.
     *
     * <p>The adapter also increments {@code responseCount} and sets
     * {@code correlationId} + {@code updatedAt} within the same atomic update when the
     * push is effective.
     *
     * @return {@code true} if the push actually mutated state (new response added or doc
     *         inserted), {@code false} if it was a dedup no-op (re-delivery). The service
     *         gates its broadcasts + counter increments on this flag — see
     *         {@code PipelineRunServiceBroadcastTest.messagingResponseReentryIsNoBroadcast}.
     */
    boolean appendResponseIfAbsent(PipelineProjectionResult.MessagingResponseResult result);

    /**
     * Set {@code status} atomically. Used post-push by the service after calling
     * {@code projection.nextItemStatusAfterResponse(itemPostPush, acceptedCount)} to
     * decide the new value.
     */
    void updateStatus(String fileName, PipelineItemStatus status);

    /**
     * Paginated listing of items belonging to a specific run, for the read side
     * (Fase 6 — route of {@code GET /api/pipeline/runs/{correlationId}/items}). Sort
     * order is {@code fileName ASC} (stable alphabetical). The {@code correlationId}
     * filter is NOT optional (it is a first-class method argument — the invariant "items
     * of a given run" is part of the contract); {@code criteria.status()} is applied
     * only when non-null.
     *
     * <p>Note that the adapter does NOT verify "the run exists" — that precondition is
     * the service's responsibility (lives in
     * {@code application.QueryPipelineRunService.listItemsOfRun}, which raises
     * {@link org.poscompiler.liverflow.shared.core.service.PipelineRunNotFoundException} before
     * calling this method). An unknown {@code correlationId} will simply return an empty
     * page here.
     *
     * @param correlationId identity of the parent run; the adapter filters by
     *                      {@code correlationId.is(X)}
     * @param criteria      filter + pagination; never {@code null}
     * @return a non-null {@link PageOf} of {@link PipelineItem} core records
     */
    PageOf<PipelineItem> findItemsByRun(String correlationId, ItemListCriteria criteria);
}
