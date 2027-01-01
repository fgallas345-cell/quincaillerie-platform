# syntax=docker/dockerfile:1
#
# Image de payment-service, en trois étapes (comme catalog-service) :
#   1. build       : toutes les dépendances (TypeScript, Nest CLI...) pour compiler ;
#   2. dependances : seulement les dépendances d'exécution (sans TypeScript ni outils de test) ;
#   3. runtime     : Node + le code compilé + les dépendances d'exécution. Rien d'autre.
#
# Construction, depuis la racine du dépôt :
#   docker build -t quincaillerie/payment-service:local services/payment-service

ARG IMAGE_NODE=node:24.24.0-alpine3.25

# ---------- Étape 1 : compiler ----------
FROM ${IMAGE_NODE} AS build
WORKDIR /build

# D'abord ce qui décrit les dépendances : tant que package.json et le lock ne changent pas,
# Docker réutilise cette couche et ne réinstalle rien, même si le code change.
# .npmrc et « allowScripts » (package.json) s'appliquent : aucun script d'installation
# refusé ne s'exécute dans l'image (vérifié avec --foreground-scripts).
COPY package.json package-lock.json .npmrc ./
# npm ci : installe EXACTEMENT le lock, et échoue s'il ne correspond pas à package.json.
RUN --mount=type=cache,target=/root/.npm npm ci --no-audit --no-fund

COPY tsconfig.json tsconfig.build.json nest-cli.json ./
COPY src/ src/
RUN npm run build

# ---------- Étape 2 : dépendances d'exécution ----------
FROM ${IMAGE_NODE} AS dependances
WORKDIR /deps
COPY package.json package-lock.json .npmrc ./
# --omit=dev : sans Vitest, oxlint, pino-pretty... (moins de paquets, donc moins de failles
# possibles dans l'image finale).
# --omit=optional : sans les dépendances optionnelles, toutes inutiles ici. Sans lui,
# TypeScript entrerait dans l'image (dépendance pair optionnelle de @nestjs/swagger, pour un
# plugin de compilation), ainsi que gRPC et protobuf (sondes gRPC de Terminus, non utilisées)
# et pg-cloudflare (pour Cloudflare Workers). Vérifié dans package-lock.json.
RUN --mount=type=cache,target=/root/.npm npm ci --omit=dev --omit=optional --no-audit --no-fund

# ---------- Étape 3 : exécuter ----------
FROM ${IMAGE_NODE} AS runtime

# Correctifs de sécurité d'Alpine publiés après l'image de base (comme les autres services).
# npm n'est pas utile à l'exécution : on le retire, avec ses propres dépendances et failles.
RUN apk upgrade --no-cache \
    && rm -rf /usr/local/lib/node_modules/npm /usr/local/bin/npm /usr/local/bin/npx

ENV NODE_ENV=production
# Tas de Node à 75 % de la mémoire du CONTENEUR (comme MaxRAMPercentage=75 pour la JVM).
# Sans ce réglage, Node a mesuré 259 Mio de tas pour un conteneur limité à 256 Mio : sous
# charge, le noyau tuerait le conteneur (OOM) au lieu d'une erreur mémoire journalisée.
ENV NODE_OPTIONS=--max-old-space-size-percentage=75
WORKDIR /app

# L'image Node fournit déjà un utilisateur sans privilèges : « node » (uid 1000).
COPY --from=dependances --chown=node:node /deps/node_modules ./node_modules
COPY --from=build --chown=node:node /build/dist ./dist
COPY --chown=node:node package.json ./

USER node
EXPOSE 8084

# Forme JSON : Node est le processus n°1 et reçoit SIGTERM directement. Attention : un
# processus n°1 qui n'écoute pas SIGTERM l'ignore ; ici Nest l'écoute
# (enableShutdownHooks) et ferme proprement RabbitMQ, le relais de l'outbox et la base.
ENTRYPOINT ["node", "dist/main.js"]
