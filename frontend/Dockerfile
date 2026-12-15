FROM node:22-alpine AS build
WORKDIR /build
COPY package.json package-lock.json ./
RUN npm ci
COPY . .
ARG VITE_DEMO_SEED=false
RUN npm run build

FROM nginx:1.30-alpine
# Pick up Alpine security fixes, then run unprivileged: pid in /tmp, generated config and caches owned by nginx.
RUN apk upgrade --no-cache \
  && sed -i -e '/^user /d' -e 's#^pid .*#pid /tmp/nginx.pid;#' /etc/nginx/nginx.conf \
  && chown -R nginx:nginx /etc/nginx/conf.d /var/cache/nginx
USER nginx
ENV API_UPSTREAM=api:8181
COPY nginx.conf /etc/nginx/templates/default.conf.template
COPY --from=build /build/dist /usr/share/nginx/html
EXPOSE 8080
