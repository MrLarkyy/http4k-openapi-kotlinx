package io.github.mrlarkyy.http4k.openapi.samples.javausage;

import io.github.mrlarkyy.http4k.openapi.http4k.KotlinxApiRenderer;
import java.util.List;
import kotlin.Pair;
import kotlin.Unit;
import kotlin.jvm.JvmClassMappingKt;
import org.http4k.contract.ContractRoute;
import org.http4k.contract.ExtensionsKt;
import org.http4k.contract.JsonErrorResponseRenderer;
import org.http4k.contract.openapi.ApiInfo;
import org.http4k.contract.openapi.OpenApiVersion;
import org.http4k.contract.openapi.v3.OpenApi3;
import org.http4k.contract.openapi.v3.OpenApi3SecurityRendererKt;
import org.http4k.core.Method;
import org.http4k.core.Response;
import org.http4k.core.Status;
import org.http4k.format.AutoMarshallingJsonKt;
import org.http4k.format.KotlinxSerialization;
import org.http4k.lens.BiDiBodyLens;
import org.http4k.lens.ContentNegotiation;
import org.http4k.routing.RoutingHttpHandler;

/** The quick start contract, written in Java. */
public final class ItemsContract {
    private ItemsContract() {
    }

    /** A contract with one route, which serves its OpenAPI document at {@code /openapi.json}. */
    public static RoutingHttpHandler create() {
        // snippet:start java-contract
        KotlinxSerialization json = KotlinxSerialization.INSTANCE;
        BiDiBodyLens<Item> lens = AutoMarshallingJsonKt
                .httpBodyLens(null, ContentNegotiation.Companion.getNone(), json.getDefaultContentType())
                .map(text -> json.asA(text, JvmClassMappingKt.getKotlinClass(Item.class)), json::asFormatString)
                .toLens();
        Item item = new Item("pen", 3, new Inner("i-1"));

        ContractRoute route = ExtensionsKt.meta("/items", meta -> {
                    meta.setSummary("Create an item");
                    meta.setDescription("Creates an item from the request body.");
                    meta.receiving(new Pair<>(lens, item), null, null);
                    meta.returningStatus(Status.OK, new Pair<>(lens, item), null, null, null);
                    return Unit.INSTANCE;
                })
                .bindContract(Method.POST)
                .to(request -> Response.create(Status.OK));

        return ExtensionsKt.contract(contract -> {
            contract.setRenderer(new OpenApi3<>(
                    new ApiInfo("Items API", "1.0.0", null),
                    json,
                    List.of(),
                    new KotlinxApiRenderer(json),
                    OpenApi3SecurityRendererKt.getOpenApi3SecurityRenderer(),
                    new JsonErrorResponseRenderer<>(json),
                    List.of(),
                    OpenApiVersion._3_1_0));
            contract.setDescriptionPath("/openapi.json");
            contract.getRoutes().plusAssign(route);
            return Unit.INSTANCE;
        });
        // snippet:end java-contract
    }
}
