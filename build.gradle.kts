plugins {
    base
}

// Run build-logic's tests too.
tasks.check {
    dependsOn(gradle.includedBuild("build-logic").task(":check"))
}
