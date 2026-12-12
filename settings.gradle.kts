pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "d3mons"

include(
    ":geometry",
    ":array",
    ":color",
    ":scale",
    ":interpolate",
    ":time",
    ":render",
    ":shape",
    ":axis",
    ":hierarchy",
    ":random",
    ":motion",
    ":force",
    ":quadtree",
    ":interact",
    ":chord",
    ":sankey",
    ":delaunay",
    ":contour",
    ":dsv",
    ":format",
    ":backend-svg",
    ":compose",
    ":backend-skiko",
    ":samples",
    ":examples",
    ":examples-compose",
)
