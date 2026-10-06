package org.poscompiler.core.mapper;

import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Generic contract for mapping between a source object (typically a DTO or
 * domain entity) and a target object (typically a JAXB-annotated XML binding
 * class, e.g. one using {@code @XmlAccessorType} / {@code @XmlElement} such as
 * {@code AddressXML} or {@code EnactorExchangeRateXML}).
 *
 * <p>Implementations are expected to translate the fields of {@code S} into
 * the corresponding fields of {@code T}, applying any placeholder or default
 * values required by the target XML schema (see {@code Constants.PLACE_HOLDER_ENACTOR_OUTPUT}
 * as used in generated binding classes).</p>
 *
 * @param <S> the source type (e.g. a DTO or domain entity)
 * @param <T> the target type (e.g. a JAXB XML binding class)
 */
public interface Mapper<S, T> {

    /**
     * Maps a single source record into its corresponding XML binding representation.
     *
     * @param record the source record to map; implementations should decide
     *               how to handle a {@code null} input
     * @return the mapped XML binding instance
     */
    T mapToXML(S record);

    /**
     * Maps a list of source records into their corresponding XML binding
     * representations. Default implementation delegates to {@link #mapToXML(Object)}
     * for each element, so implementing classes do not need to override this
     * unless custom batch logic is required.
     *
     * <p>{@code null} elements in the input list are filtered out. A {@code null}
     * list returns an empty list rather than {@code null}.</p>
     *
     * @param records the list of source records to map
     * @return an immutable-safe list of mapped XML binding instances, never {@code null}
     */
    default List<T> mapToXML(List<S> records) {
        if (records == null) {
            return List.of();
        }
        return records.stream()
                .filter(Objects::nonNull)
                .map(this::mapToXML)
                .collect(Collectors.toList());
    }
}