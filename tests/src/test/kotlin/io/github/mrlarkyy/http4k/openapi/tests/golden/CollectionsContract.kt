package io.github.mrlarkyy.http4k.openapi.tests.golden

import kotlinx.serialization.Serializable
import org.http4k.contract.ContractRoute
import org.http4k.contract.meta
import org.http4k.core.Body
import org.http4k.core.Method.GET
import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status.Companion.OK
import org.http4k.core.with
import org.http4k.format.KotlinxSerialization.auto

/**
 * One contract with lists, sets, maps, a type that recurs by itself, two that recur through each other, two
 * instantiations of a generic class and a list as a body next to a single element of it.
 */
object CollectionsContract {
    @Serializable
    enum class Side {
        LEFT,
        RIGHT,
    }

    @Serializable
    data class Item(
        val name: String,
        val quantity: Int = 1,
    )

    @Serializable
    data class Box<T>(
        val value: T,
    )

    @Serializable
    data class Tree(
        val label: String,
        val children: List<Tree>,
        val next: Tree?,
    )

    @Serializable
    data class Ping(
        val pong: Pong?,
    )

    @Serializable
    data class Pong(
        val pings: List<Ping>,
    )

    @Serializable
    data class Catalog(
        val items: List<Item>,
        val tags: Set<String>,
        val grid: List<List<Int>>,
        val gaps: List<Item?>,
        val maybeItems: List<Item>?,
        val byName: Map<String, Item>,
        val byNumber: Map<Int, String>,
        val bySide: Map<Side, List<Long>>,
        val counted: Box<Int>,
        val titled: Box<String>,
        val tree: Tree,
        val ping: Ping,
    )

    private val item = Item("pen", 2)

    val catalog =
        Catalog(
            items = listOf(item),
            tags = setOf("new"),
            grid = listOf(listOf(1, 2), emptyList()),
            gaps = listOf(item, null),
            maybeItems = null,
            byName = mapOf("pen" to item),
            byNumber = mapOf(1 to "one"),
            bySide = mapOf(Side.LEFT to listOf(3L)),
            counted = Box(4),
            titled = Box("title"),
            tree = Tree("root", listOf(Tree("leaf", emptyList(), null)), null),
            ping = Ping(Pong(listOf(Ping(null)))),
        )

    val items = listOf(item, Item("ink"))

    val single = item

    private val catalogLens = Body.auto<Catalog>().toLens()
    private val itemsLens = Body.auto<List<Item>>().toLens()
    private val itemLens = Body.auto<Item>().toLens()

    /** The body that the lens of the contract writes for [catalog]. */
    fun encodedCatalog(): String = Response(OK).with(catalogLens of catalog).bodyString()

    /** The body that the lens of the contract writes for [items]. */
    fun encodedItems(): String = Response(OK).with(itemsLens of items).bodyString()

    /** The body that the lens of the contract writes for [single]. */
    fun encodedItem(): String = Response(OK).with(itemLens of single).bodyString()

    fun routes(): List<ContractRoute> {
        val create =
            "/catalogs" meta {
                summary = "Create a catalog"
                tags += RouteTags.of("catalogs", "Catalog operations")
                description = "Stores a catalog."
                receiving(catalogLens to catalog)
                returning(OK, catalogLens to catalog)
            } bindContract POST to { _: Request -> Response(OK) }

        val list =
            "/items" meta {
                summary = "List items"
                tags += RouteTags.of("catalogs", "Catalog operations")
                description = "Returns every item."
                returning(OK, itemsLens to items)
            } bindContract GET to { _: Request -> Response(OK) }

        val first =
            "/items/first" meta {
                summary = "First item"
                tags += RouteTags.of("catalogs", "Catalog operations")
                description = "Returns the first item."
                returning(OK, itemLens to single)
            } bindContract GET to { _: Request -> Response(OK) }

        return listOf(create, list, first)
    }
}
