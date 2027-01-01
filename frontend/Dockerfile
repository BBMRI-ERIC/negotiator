FROM node:lts-krypton AS  build-stage
WORKDIR /app
COPY package.json yarn.lock .yarnrc.yml ./
COPY .yarn ./.yarn
ENV CYPRESS_INSTALL_BINARY=0
RUN yarn install --immutable
COPY . .
RUN yarn build

FROM nginx/nginx-unprivileged:1.31.11-perl@sha256:39a3b66e251d0a948704c78f815549165f77ff1469ef8e8a54b83ba7aed40b32 AS production-stage
ARG NGINX_UID=101
WORKDIR /app
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --chown=${NGINX_UID}:${NGINX_UID} src/assets/scss /app/assets
COPY --chown=${NGINX_UID}:${NGINX_UID} start.sh .
COPY --chown=${NGINX_UID}:${NGINX_UID} --from=build-stage /app/dist .
USER ${NGINX_UID}
CMD ["./start.sh"]
