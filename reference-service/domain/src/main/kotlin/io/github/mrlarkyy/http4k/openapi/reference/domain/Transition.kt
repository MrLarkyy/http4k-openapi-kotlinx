package io.github.mrlarkyy.http4k.openapi.reference.domain

import io.github.mrlarkyy.http4k.openapi.reference.domain.event.DomainEvent

/** Outcome of a state change: the new [state] and the [events] that record the change. */
public data class Transition<T>(
    val state: T,
    val events: List<DomainEvent>,
)
