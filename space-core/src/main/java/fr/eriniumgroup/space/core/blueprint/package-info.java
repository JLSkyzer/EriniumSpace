/**
 * Les constructions : un plan ({@link fr.eriniumgroup.space.core.blueprint.Blueprint}) est une boîte de blocs, avec les
 * données de ses blocs, ses entités, ses ancres, écrite dans un format à elle
 * ({@link fr.eriniumgroup.space.core.blueprint.BlueprintCodec}, fichiers {@code .bp}) et que
 * {@link fr.eriniumgroup.space.core.blueprint.Transform} tourne et retourne.
 *
 * <p>Java pur : ni Minecraft ni Forge. Un bloc y est un texte (son nom et ses propriétés, comme
 * {@code minecraft:oak_door[facing=east,half=lower]}), ses données et celles des entités des octets que le moteur lit
 * avec le jeu, sans que ce paquet n'en sache rien.
 */
package fr.eriniumgroup.space.core.blueprint;
