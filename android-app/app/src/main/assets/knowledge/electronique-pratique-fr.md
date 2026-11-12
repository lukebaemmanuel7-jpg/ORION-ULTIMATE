# Électronique et systèmes électriques — Référence ORION
Édition hors ligne 1.0

## Grandeurs électriques
La tension U se mesure en volts, le courant I en ampères, la résistance R en ohms, la capacité C en farads, l'inductance L en henrys et la puissance P en watts. La loi d'Ohm U=RI relie tension, courant et résistance pour un conducteur ohmique. P=UI ; l'énergie E=P×t. Les préfixes : kilo 10³, méga 10⁶, milli 10⁻³, micro 10⁻⁶, nano 10⁻⁹.

## Composants passifs
Une résistance limite le courant, divise une tension ou polarise un composant. Sa puissance nominale doit être respectée. Un condensateur stocke de l'énergie dans un champ électrique ; il filtre, découple ou temporise. Sa capacité, tension nominale, polarité éventuelle et température doivent être adaptées. Une bobine stocke de l'énergie magnétique et s'oppose aux variations de courant. Les composants réels ont tolérance, pertes et limites thermiques.

En série, les résistances s'additionnent. En parallèle, l'inverse de la résistance équivalente est la somme des inverses. Pour des condensateurs en parallèle, les capacités s'additionnent ; en série, les inverses s'additionnent. Une constante de temps RC vaut τ=RC. Après environ cinq constantes de temps, la charge ou décharge d'un circuit RC simple est proche de son état final.

## Semi-conducteurs
Une diode conduit principalement dans un sens et possède une tension directe dépendant du matériau et du courant. Une LED émet de la lumière et nécessite une limitation de courant. Un transistor bipolaire est commandé par un courant de base ; un MOSFET est commandé par la tension grille-source. Les transistors peuvent commuter ou amplifier. Un circuit intégré rassemble plusieurs fonctions dans un boîtier. Vérifier brochage, polarité, tension maximale, courant et dissipation thermique dans la fiche technique.

## Alimentation et régulation
Une alimentation convertit une énergie d'entrée en tension adaptée. Un régulateur linéaire dissipe sous forme de chaleur une partie de la puissance ; un convertisseur à découpage peut être plus efficace mais produit des parasites. La puissance dissipée doit rester sous les limites thermiques. Une batterie possède une tension nominale, une capacité et un courant admissible. Utiliser un chargeur conçu pour sa chimie et sa configuration. Ne jamais court-circuiter, percer, chauffer ou charger sans surveillance une batterie endommagée.

## Signaux et mesures
Un signal continu garde une polarité constante ; un signal alternatif varie dans le temps. L'amplitude, fréquence, période, phase et forme d'onde décrivent un signal. Un multimètre mesure tension, courant, résistance et parfois capacité ou fréquence. Lire le mode et les bornes avant toute mesure. Une mesure de résistance ou de continuité s'effectue circuit hors tension et condensateurs déchargés selon une procédure sûre. Le mode ampèremètre se place en série, jamais directement aux bornes d'une source. Pour apprendre, utiliser uniquement des montages basse tension isolés et limités en courant.

## Lecture d'un schéma
Un schéma représente les connexions et fonctions, pas nécessairement la disposition physique. Identifier alimentation, masse, entrées, sorties et références. Vérifier les symboles, numéros de broches, polarités et valeurs. Comparer la nomenclature avec le circuit réel. Une fiche technique indique conditions de fonctionnement recommandées, valeurs absolues maximales, brochage, caractéristiques et circuits d'application.

## Méthode de diagnostic non dangereuse
1. Décrire le symptôme et les circonstances d'apparition.
2. Débrancher l'alimentation avant inspection visuelle.
3. Rechercher connecteur desserré, composant visiblement endommagé ou corrosion sans toucher une partie dangereuse.
4. Consulter le schéma et les spécifications.
5. Effectuer uniquement des mesures basse tension adaptées, avec appareil et pointes en bon état.
6. Comparer les mesures aux valeurs documentées.
7. Modifier une variable à la fois et vérifier le résultat.
Ne pas ouvrir une alimentation secteur, un téléviseur, un micro-ondes, un onduleur ou un appareil contenant des condensateurs haute tension. Les réparations sur secteur et batteries lithium endommagées sont réservées à des professionnels qualifiés.

## Pannes courantes à comprendre
Une absence totale de fonctionnement peut venir de l'alimentation, d'un câble, d'un fusible ou d'une protection activée. Une tension qui s'effondre sous charge peut indiquer une source trop faible, une résistance de contact ou un court-circuit. Un échauffement excessif peut résulter d'une surcharge, d'une mauvaise ventilation ou d'un composant mal dimensionné. Un signal bruité peut provenir d'un mauvais découplage, d'une masse inadéquate ou d'interférences. Ces symptômes ne suffisent pas à identifier une cause sans mesures sûres et documentation.

## Électronique numérique
Un niveau logique représente généralement 0 ou 1 dans une plage de tension définie. Les portes ET, OU et NON réalisent des fonctions booléennes. Un basculeur mémorise un état ; une horloge synchronise un circuit séquentiel. Un microcontrôleur regroupe processeur, mémoire et périphériques. Les interfaces courantes comprennent GPIO, UART, I²C, SPI et USB. Toujours vérifier les niveaux logiques et les limites de courant avant de relier deux cartes.

## Réparation et maintenance
Documenter les symptômes, photographier les connexions hors tension, identifier les références exactes et consulter les manuels. Utiliser des outils isolés et adaptés. Protéger contre l'électricité statique. Ne jamais remplacer un composant par une référence choisie uniquement à partir de sa forme : tension, courant, puissance, fréquence, boîtier et brochage comptent. Si une panne implique secteur, haute tension, batterie gonflée ou odeur anormale, arrêter l'intervention et faire appel à un technicien qualifié.
