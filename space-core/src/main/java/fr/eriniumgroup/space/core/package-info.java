/**
 * Valeurs de base de l'univers, sans Minecraft ni Forge.
 *
 * <p>Les paquets du cœur visibles des mods, et les seuls que porte le jar de l'API, sont celui-ci, {@code bodies},
 * {@code coordinates}, {@code environment}, {@code motion}, {@code orbits}, {@code vessels}, ainsi que les types de
 * stockage
 * {@code storage.Key}, {@code storage.Transaction} et {@code storage.StorageBackend}. Tout le reste est interne au
 * moteur et peut changer sans préavis. La liste fait foi dans {@code build.gradle} à la racine
 * ({@code publicCorePackages} et {@code publicCoreStorage}).
 *
 * <p>Les valeurs sont immuables : elles se lisent et se gardent depuis n'importe quel fil.
 */
package fr.eriniumgroup.space.core;
