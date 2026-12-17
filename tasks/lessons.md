# Leçons propres à ce dépôt

Format : [date] | ce qui a mal tourné | cause | règle.

- [17/12] | Aire d'atterrissage protégée contre la casse mais pas contre la pose ; pas de tir retrouvé en balayant la
  colonne, qu'un joueur pouvait tromper ; astéroïde rebâti (et ses minerais) quand le bloc manquait | protections
  écrites au fil des cas, et état du lieu déduit du monde que les joueurs modifient | pour toute zone protégée,
  passer la liste : casser, poser, seaux, pistons, explosions, projectiles, clic sur bloc ; ce qui a été bâti par le
  mod s'enregistre, on ne le redéduit pas des blocs.
- [17/12] | Un joueur renvoyé sur le pont d'observation n'avait aucune sortie | repli « sûr » jamais essayé comme un
  joueur | toute téléportation de repli doit avoir son essai « et de là, comment on rentre ? ».

- [2026-12-17] | Livré 7 lots sans API Java, avec peu de réglages et un rayon de planète purement décoratif ; Killian l'a découvert en posant la question. | Le cahier disait « un moddeur l'utilise » et « rayon (variable) » ; je n'ai posé aucune question là-dessus et ma conception promettait « toutes les valeurs configurables » sans le vérifier à la fin. | Pour un mod destiné à des moddeurs : demander au départ ce qu'un moddeur et un admin doivent pouvoir lire, régler, intercepter et remplacer ; à la fin de chaque lot, confronter chaque promesse de la conception au code.

- [2026-12-17] | Un essai en jeu existant a échoué dès la deuxième passe (« built in someone else's cell ») et semblait lié à AxionEngine éteint. | Le monde des GameTests (`run/gametest/world`) restait d'une passe à l'autre : la parcelle voisine appartenait déjà à un joueur factice d'une passe précédente. | Un essai en jeu part d'un monde neuf (`prepareRunGameTestServer` l'efface) ; avant d'imputer un échec à la variable qu'on essaie, le rejouer sans elle sur le même état.
