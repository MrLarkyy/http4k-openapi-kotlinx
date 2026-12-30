package io.github.mrlarkyy.http4k.openapi.reference.domain.order

import java.util.UUID

/** Identity of the customer who places an [Order]. */
@JvmInline
public value class CustomerId(
    public val value: UUID,
)
