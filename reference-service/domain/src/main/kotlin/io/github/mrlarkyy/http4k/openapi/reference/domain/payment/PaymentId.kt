package io.github.mrlarkyy.http4k.openapi.reference.domain.payment

import java.util.UUID

/** Identity of a [Payment]. */
@JvmInline
public value class PaymentId(
    public val value: UUID,
)
