# syntax=docker/dockerfile:1
#
# Image d'inventory-service, construite en deux étapes (« multi-stage build ») :
#   1. build   : un JDK complet compile le code et produit le JAR ;
#   2. runtime : un simple JRE exécute le JAR. Le JDK, Maven, le code source et le cache
#                Maven restent dans l'étape 1 et ne sont pas dans l'image finale.
#
# Construction, depuis la racine du dépôt :
#   docker build -t quincaillerie/inventory-service:local services/inventory-service

# ---------- Étape 1 : construire ----------
FROM eclipse-temurin:25.0.5_8-jdk-alpine-3.24 AS build
WORKDIR /build

# D'abord uniquement ce qui décrit les dépendances. Docker met chaque étape en cache :
# tant que pom.xml ne change pas, le téléchargement des dépendances n'est pas refait,
# même si le code change. --chmod rend mvnw exécutable quel que soit le poste d'origine.
COPY --chmod=755 mvnw ./
COPY .mvn/ .mvn/
COPY pom.xml ./
# --mount=type=cache : le dépôt Maven (~/.m2) est gardé entre deux constructions,
# sans finir dans l'image.
RUN --mount=type=cache,target=/root/.m2 ./mvnw -B -q dependency:go-offline

# Puis le code. Les tests ne tournent pas ici : ils ont besoin de Docker (Testcontainers)
# et tournent déjà dans « mvnw verify » et dans la CI, avant toute construction d'image.
COPY src/ src/
RUN --mount=type=cache,target=/root/.m2 ./mvnw -B -q package -DskipTests

# Découpe le JAR en couches : les dépendances (qui changent rarement) séparées du code
# (qui change à chaque commit). Une nouvelle version ne renvoie que la petite couche du code.
# Destination en chemin absolu : un chemin relatif ne donne pas le dossier attendu.
RUN java -Djarmode=tools -jar target/inventory-service.jar extract --layers --destination /build/extrait

# ---------- Étape 2 : exécuter ----------
FROM eclipse-temurin:25.0.5_8-jre-alpine-3.24 AS runtime

# Correctifs de sécurité d'Alpine publiés après la construction de l'image de base
# (failles trouvées par Trivy dans openssl et busybox). --no-cache : pas d'index apk
# laissé dans l'image.
# Utilisateur sans privilèges : si une faille permettait d'exécuter du code dans le
# conteneur, l'attaquant ne serait pas root.
RUN apk upgrade --no-cache \
    && addgroup -S app && adduser -S -G app app
WORKDIR /app

# Du plus stable au plus changeant : Docker réutilise les couches du haut.
COPY --from=build --chown=app:app /build/extrait/dependencies/ ./
COPY --from=build --chown=app:app /build/extrait/spring-boot-loader/ ./
COPY --from=build --chown=app:app /build/extrait/snapshot-dependencies/ ./
COPY --from=build --chown=app:app /build/extrait/application/ ./

USER app
EXPOSE 8083

# MaxRAMPercentage : la JVM prend au plus 75 % de la mémoire du CONTENEUR (et non de la
# machine hôte), le reste servant à la pile, au code natif et au système.
# Forme JSON (exec) : Java est le processus n°1 et reçoit directement le signal d'arrêt,
# ce qui permet l'arrêt propre (server.shutdown: graceful).
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "inventory-service.jar"]
