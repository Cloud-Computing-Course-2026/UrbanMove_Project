package com.urbanmove.fleet.application;

import com.urbanmove.fleet.domain.Fleet.Vehicle;
import com.urbanmove.fleet.domain.Fleet.VehicleType;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class CatalogQueryTest {
    private final FleetStore store = mock(FleetStore.class);
    private final FleetService service = new FleetService(store);
    private final CatalogQuery.Filters filters =
            new CatalogQuery.Filters(null, VehicleType.BICYCLE, CatalogQuery.Status.AVAILABLE);
    private final Vehicle item = Vehicle.register(UUID.randomUUID(), VehicleType.BICYCLE);

    @Test
    void continuationUsesTheLastReturnedRowAndExcludesTheLookahead() {
        var extra = Vehicle.register(UUID.randomUUID(), VehicleType.BICYCLE);
        when(store.search(filters, null, 2)).thenReturn(List.of(item, extra));
        var page = service.catalog(new CatalogQuery(filters, null, 1));
        assertThat(page.items()).containsExactly(item);
        assertThat(page.nextAfter()).isEqualTo(item.id());
    }

    @Test
    void fullFinalPageNeedsNoFurtherRequest() {
        UUID after = UUID.randomUUID();
        when(store.search(filters, after, 2)).thenReturn(List.of(item));
        var page = service.catalog(new CatalogQuery(filters, after, 1));
        assertThat(page.items()).containsExactly(item);
        assertThat(page.nextAfter()).isNull();
    }

    @Test
    void limitsApplyToNonHttpCallersToo() {
        for (int limit : List.of(0, -1, 101, Integer.MAX_VALUE)) {
            assertThatIllegalArgumentException().isThrownBy(() -> new CatalogQuery(filters, null, limit));
        }
    }
}
