package fr.eriniumgroup.space.api.regions;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Owner;
import java.util.Optional;
import net.minecraft.server.level.ServerPlayer;

/**
 * Dit à qui est la machine d'un autre mod, c'est-à-dire son faux joueur ({@code FakePlayer} de Forge). Sans résolveur, ou
 * quand aucun ne connaît la machine, elle n'a aucun propriétaire : une région ne la laisse agir que si son type
 * l'accepte ({@link RegionType#mayAffect}).
 *
 * <p>Déclaré avec {@link fr.eriniumgroup.space.api.RegisterSpaceEvent#machineOwner}, par le mod qui sait à qui est sa
 * machine : un déployeur posé par un joueur répond le joueur. Plusieurs résolveurs peuvent coexister : ils sont
 * interrogés dans l'ordre de leur déclaration et le premier qui répond l'emporte.
 *
 * <p>La machine d'un propriétaire a ses droits <em>de bâtir</em> sur la région d'un propriétaire : elle passe si son
 * propriétaire est celui de la région, ou si c'est un joueur ({@link Owner#PLAYER}) à qui le propriétaire de la région
 * donne ce droit ({@code OwnershipService.may}). Les droits d'opérateur de ce joueur ne comptent pas. Appelé depuis le
 * fil du serveur ; une réponse qui lève vaut « inconnu ».
 */
public interface MachineOwners {

    /** {@return l'identifiant du résolveur, unique parmi les mods : il nomme les deux mods si deux le prennent} */
    Id id();

    /**
     * {@return à qui est la machine que ce faux joueur représente ; vide si ce résolveur ne la connaît pas}
     *
     * @param fakePlayer le faux joueur qui agit, un {@code FakePlayer} de Forge
     */
    Optional<Owner> ownerOf(ServerPlayer fakePlayer);
}
