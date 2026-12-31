package io.github.mrlarkyy.http4k.openapi.reference.domain.order

import java.util.UUID

/** Identity of an [Order]. */
@JvmInline
public value class OrderId(
    public val value: UUID,
)
