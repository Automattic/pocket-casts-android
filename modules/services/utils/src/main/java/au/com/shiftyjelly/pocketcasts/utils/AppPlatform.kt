package au.com.shiftyjelly.pocketcasts.utils

import com.automattic.eventhorizon.DeviceType

enum class AppPlatform(
    val analyticsValue: DeviceType,
    val userAgentValue: String,
) {
    Automotive(
        analyticsValue = DeviceType.Car,
        userAgentValue = "Car",
    ),
    Phone(
        analyticsValue = DeviceType.Phone,
        userAgentValue = "Phone",
    ),
    WearOs(
        analyticsValue = DeviceType.Watch,
        userAgentValue = "Watch",
    ),
    Tv(
        analyticsValue = DeviceType.Tv,
        userAgentValue = "TV",
    ),
}
