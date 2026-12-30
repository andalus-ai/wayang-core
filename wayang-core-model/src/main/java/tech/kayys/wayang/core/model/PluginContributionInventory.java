package tech.kayys.wayang.core.model;

import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Immutable, duplicate-safe inventory of a plugin's typed contributions.
 * Package profile is derived from declared contribution surfaces, never from
 * permissions, runtime availability, or trust.
 */
public final class PluginContributionInventory {
    private final List<PluginContribution> contributions;
    private final PluginPackageProfile packageProfile;

    public PluginContributionInventory(List<PluginContribution> contributions) {
        Objects.requireNonNull(contributions, "contributions");
        this.contributions = List.copyOf(contributions);
        if (this.contributions.isEmpty()) {
            throw new IllegalArgumentException("A plugin contribution inventory must not be empty");
        }

        long uniqueIds = this.contributions.stream().map(PluginContribution::id).distinct().count();
        if (uniqueIds != this.contributions.size()) {
            throw new IllegalArgumentException("Plugin contribution IDs must be unique");
        }

        Set<PluginContributionSurface> surfaces = EnumSet.noneOf(PluginContributionSurface.class);
        this.contributions.forEach(contribution -> surfaces.add(contribution.kind().surface()));
        if (surfaces.size() == 2) {
            this.packageProfile = PluginPackageProfile.FULL_STACK;
        } else if (surfaces.contains(PluginContributionSurface.STUDIO)) {
            this.packageProfile = PluginPackageProfile.UI_ONLY;
        } else {
            this.packageProfile = PluginPackageProfile.BACKEND_ONLY;
        }
    }

    public List<PluginContribution> contributions() {
        return contributions;
    }

    public PluginPackageProfile packageProfile() {
        return packageProfile;
    }

    public List<PluginContribution> byKind(PluginContributionKind kind) {
        Objects.requireNonNull(kind, "kind");
        return contributions.stream().filter(contribution -> contribution.kind().equals(kind)).toList();
    }
}
