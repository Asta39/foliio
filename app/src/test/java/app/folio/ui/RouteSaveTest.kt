package app.folio.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class RouteSaveTest {
    @Test fun everyRouteSurvivesARoundTrip() {
        val routes = listOf(
            Route.Tabs,
            Route.Book(84),
            Route.Reader(7L, "cat-84", "https://example.org/cover.jpg"),
            Route.Reader(8L),
            Route.Shelf("science-fiction"),
            Route.Listen(84),
            Route.Settings,
        )
        routes.forEach { assertEquals(it, routeFromList(routeToList(it))) }
    }

    @Test fun anUnknownTagIsDropped() {
        assertEquals(null, routeFromList(listOf("gone", 1)))
    }
}
