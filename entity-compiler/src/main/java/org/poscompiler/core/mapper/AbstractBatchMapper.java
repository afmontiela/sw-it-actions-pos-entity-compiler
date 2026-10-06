package org.poscompiler.core.mapper;

import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Supplier;

/**
 * Reusable {@link BatchMapper} implementation that delegates individual
 * element mapping to a {@link Mapper}, then wraps the resulting list into
 * a batch object using a {@link Supplier} (to create the batch instance)
 * and a {@link BiConsumer} (to inject the mapped list into the batch,
 * e.g. {@code UserBatch::setUsers}).
 *
 * <p>This removes the need to hand-write a batch mapper class for every
 * entity: subclasses (or direct instances, since this class is not abstract
 * in the strict sense) only need to supply the element mapper, a batch
 * factory, and a setter reference.</p>
 *
 * @param <S> the source type (typically a DTO)
 * @param <T> the mapped element type (typically a JAXB XML binding class)
 * @param <B> the batch/root type that aggregates the mapped elements
 */
public class AbstractBatchMapper<S, T, B> implements BatchMapper<S, B> {

    private final Mapper<S, T> elementMapper;
    private final Supplier<B> batchFactory;
    private final BiConsumer<B, List<T>> listSetter;

    /**
     * @param elementMapper mapper used to convert each {@code S} into a {@code T}
     * @param batchFactory  factory that creates a new, empty batch instance
     * @param listSetter    function that injects the mapped list into the batch
     *                      (e.g. {@code UserBatch::setUsers})
     */
    public AbstractBatchMapper(Mapper<S, T> elementMapper,
                               Supplier<B> batchFactory,
                               BiConsumer<B, List<T>> listSetter) {
        this.elementMapper = elementMapper;
        this.batchFactory = batchFactory;
        this.listSetter = listSetter;
    }

    @Override
    public B mapToBatch(List<S> records) {
        List<T> mapped = elementMapper.mapToXML(records);
        B batch = batchFactory.get();
        listSetter.accept(batch, mapped);
        return batch;
    }
}