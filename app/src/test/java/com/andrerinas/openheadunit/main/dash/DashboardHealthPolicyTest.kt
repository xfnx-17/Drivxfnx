package com.andrerinas.openheadunit.main.dash

import com.andrerinas.openheadunit.main.dash.DashboardHealthPolicy.Action
import com.andrerinas.openheadunit.main.dash.DashboardHealthPolicy.Seen
import org.junit.Assert.assertEquals
import org.junit.Test

class DashboardHealthPolicyTest {

    private val healthy = Seen(wanted = true, exists = true, inContainer = true, dashboardHeight = 800, containerHeight = 800, classicVisible = false)

    @Test
    fun `Home pressed while the dashboard is visible builds it fresh`() {
        assertEquals(Action.REBUILD, DashboardHealthPolicy.onHomePressed(healthy))
    }

    @Test
    fun `Home pressed with only the top band left builds it fresh`() {
        assertEquals(Action.REBUILD, DashboardHealthPolicy.onHomePressed(healthy.copy(dashboardHeight = 120)))
    }

    @Test
    fun `Home after another app with a healthy dashboard keeps it`() {
        assertEquals(Action.NONE, DashboardHealthPolicy.onResume(healthy))
    }

    @Test
    fun `Home after another app with a collapsed dashboard rebuilds it`() {
        assertEquals(Action.REBUILD, DashboardHealthPolicy.onResume(healthy.copy(dashboardHeight = 120)))
    }

    @Test
    fun `resume rebuilds a detached dashboard or one under the classic home`() {
        assertEquals(Action.REBUILD, DashboardHealthPolicy.onResume(healthy.copy(inContainer = false)))
        assertEquals(Action.REBUILD, DashboardHealthPolicy.onResume(healthy.copy(classicVisible = true)))
    }

    @Test
    fun `a new home view builds the dashboard, not yet laid out is fine`() {
        assertEquals(Action.BUILD, DashboardHealthPolicy.onResume(healthy.copy(exists = false, dashboardHeight = 0)))
        assertEquals(Action.NONE, DashboardHealthPolicy.onResume(healthy.copy(dashboardHeight = 0, containerHeight = 0)))
    }

    @Test
    fun `classic home wanted removes the dashboard`() {
        assertEquals(Action.REMOVE, DashboardHealthPolicy.onHomePressed(healthy.copy(wanted = false)))
        assertEquals(Action.NONE, DashboardHealthPolicy.onResume(healthy.copy(wanted = false, exists = false)))
    }
}
