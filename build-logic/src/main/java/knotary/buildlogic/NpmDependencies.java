package knotary.buildlogic;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.gradle.api.artifacts.Dependency;
import org.gradle.api.provider.Provider;
import org.jetbrains.kotlin.gradle.npm.DefaultKotlinNpmDependency;
import org.jetbrains.kotlin.gradle.npm.KotlinNpmDependenciesCollector;
import org.jetbrains.kotlin.gradle.plugin.KotlinSourceSet;
import org.jetbrains.kotlin.gradle.plugin.sources.DefaultKotlinSourceSet;
import org.jetbrains.kotlin.gradle.targets.js.npm.NpmDependency;

/** FV-05: reads the npm dependencies that Kotlin 2.5 keeps in a source set's collector. */
final class NpmDependencies {
    private NpmDependencies() {}

    static Set<String> of(KotlinSourceSet sourceSet) {
        Set<String> found = new LinkedHashSet<>();
        if (!(sourceSet instanceof DefaultKotlinSourceSet)) {
            return found;
        }
        KotlinNpmDependenciesCollector collector =
                ((DefaultKotlinSourceSet) sourceSet)
                        .getNpmDependenciesCollector$kotlin_gradle_plugin_common();
        Provider<List<DefaultKotlinNpmDependency>> provider = collector.getNpmDependencies();
        List<DefaultKotlinNpmDependency> dependencies = provider.getOrNull();
        if (dependencies == null) {
            return found;
        }
        for (DefaultKotlinNpmDependency dependency : dependencies) {
            found.add(dependency.getName() + "@" + dependency.getVersion());
        }
        return found;
    }

    static boolean isLegacyNpmDependency(Dependency dependency) {
        return dependency instanceof NpmDependency;
    }
}
