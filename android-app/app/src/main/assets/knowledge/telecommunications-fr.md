# Télécommunications et réseaux — Référence ORION
Édition hors ligne 1.0

## Principes de transmission
Une chaîne de communication comprend une source, un émetteur, un canal, un récepteur et une destination. Le message est converti en signal. Le canal peut être une paire de cuivre, un câble coaxial, une fibre optique ou un espace radio. Les performances dépendent du débit, de la latence, de la gigue, du taux d'erreur, de l'atténuation et du bruit.

La fréquence f se mesure en hertz. La période T=1/f. La longueur d'onde λ=v/f, où v est la vitesse de propagation dans le milieu. La bande passante désigne une plage de fréquences ou, dans le langage courant des réseaux, une capacité de transmission. Ne pas confondre débit binaire et fréquence porteuse.

## Modulation et codage
La modulation adapte un signal à un canal en faisant varier une propriété d'une porteuse : amplitude, fréquence ou phase. Les systèmes numériques utilisent des symboles représentant plusieurs bits. Le codage de canal ajoute de la redondance pour détecter ou corriger des erreurs. Le multiplexage partage une ressource entre plusieurs communications : temporel, fréquentiel, par code ou par longueur d'onde en fibre.

## Antennes et propagation radio
Une antenne convertit un courant haute fréquence en onde électromagnétique et inversement. Le gain exprime la concentration de l'énergie dans certaines directions par rapport à une antenne de référence ; il ne crée pas d'énergie. La polarisation décrit l'orientation du champ électrique. Les obstacles, réflexions, diffraction, absorption, météo et interférences influencent le signal. Une ligne de transmission mal adaptée peut produire des réflexions. Les fréquences et puissances d'émission sont réglementées ; toute installation doit respecter les règles locales et les consignes de sécurité.

## Fibre optique
Une fibre guide la lumière dans un cœur entouré d'une gaine, grâce à la différence d'indice de réfraction. La fibre monomode convient aux longues distances et grands débits ; la multimode est utilisée sur des distances plus courtes, notamment dans certains réseaux locaux. Les pertes proviennent de l'absorption, diffusion, courbures et connecteurs. Les liaisons optiques nécessitent propreté des connecteurs et instruments adaptés. Ne jamais regarder dans l'extrémité d'une fibre ou d'un émetteur optique : un rayonnement peut être invisible et dangereux pour les yeux.

## Réseaux mobiles
Un réseau mobile comprend terminaux, stations de base, cœur de réseau et systèmes d'authentification. Les générations 2G, 3G, 4G et 5G ont évolué en capacité, latence, efficacité spectrale et services. Le débit réel dépend du spectre disponible, de la distance, des obstacles, de la charge de cellule, du terminal et du backhaul. Le handover transfère une connexion d'une cellule à une autre. Une carte SIM ou eSIM permet l'identification et l'authentification de l'abonné selon les mécanismes du réseau.

## Wi-Fi et Ethernet
Ethernet relie des appareils dans un réseau local filaire. Le Wi-Fi utilise des bandes radio et des mécanismes de partage du médium. Le point d'accès relie les appareils sans fil au réseau local. Les canaux peuvent se chevaucher et créer des interférences. Un réseau sécurisé utilise un chiffrement moderne, un mot de passe robuste et un firmware à jour. Éviter les réseaux ouverts pour les opérations sensibles.

## Diagnostic de connectivité
Commencer par vérifier l'alimentation et l'état des voyants. Vérifier si l'appareil obtient une adresse IP, un préfixe, une passerelle et des serveurs DNS. Tester la passerelle locale, puis la résolution DNS, puis l'accès au service. Si l'adresse IP répond mais pas le nom, suspecter DNS. Si aucun appareil ne se connecte, examiner routeur ou liaison opérateur. Si un seul appareil échoue, vérifier sa configuration, son mode avion, ses restrictions et ses mises à jour. Consigner heure, lieu, opérateur, technologie et message d'erreur sans divulguer de données privées.

## Téléphonie et voix
La voix peut être transportée par commutation de circuits ou par paquets IP. La voix sur IP convertit le son en paquets et utilise des mécanismes de signalisation, codecs et contrôle de qualité. Un codec compresse la voix ; le choix influe sur débit et qualité. La latence, la gigue et la perte de paquets peuvent rendre une conversation difficile. Un tampon de gigue compense des variations de délai au prix d'un peu de latence.

## Énergie et installation
Les équipements réseau doivent disposer d'une alimentation stable, d'une ventilation adaptée et d'une mise à la terre conforme. Le PoE transporte énergie et données sur un câble Ethernet compatible, dans les limites de la norme et de l'équipement. Les installations sur pylône, toit ou lignes électriques présentent des risques de chute, foudre et électrocution : elles sont réservées à des professionnels formés et équipés.
