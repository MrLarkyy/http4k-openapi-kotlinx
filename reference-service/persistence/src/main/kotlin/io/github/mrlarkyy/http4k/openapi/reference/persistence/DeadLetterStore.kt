package io.github.mrlarkyy.http4k.openapi.reference.persistence

import io.github.mrlarkyy.http4k.openapi.reference.persistence.generated.Tables.DEAD_LETTER
import org.jooq.SQLDialect
import org.jooq.impl.DSL
import javax.sql.DataSource

/** Records that a consumer could not process, kept as they arrived. */
public class DeadLetterStore(
    dataSource: DataSource,
) {
    private val context = DSL.using(dataSource, SQLDialect.POSTGRES)

    /** Stores the record at [offset] of [partition] of [topic]; storing it again changes nothing. */
    public fun add(
        topic: String,
        partition: Int,
        offset: Long,
        key: ByteArray?,
        value: ByteArray?,
        reason: String,
    ) {
        context
            .insertInto(DEAD_LETTER)
            .set(DEAD_LETTER.TOPIC, topic)
            .set(DEAD_LETTER.PARTITION_NUMBER, partition)
            .set(DEAD_LETTER.RECORD_OFFSET, offset)
            .set(DEAD_LETTER.RECORD_KEY, key)
            .set(DEAD_LETTER.RECORD_VALUE, value)
            .set(DEAD_LETTER.REASON, reason)
            .onConflictDoNothing()
            .execute()
    }
}
