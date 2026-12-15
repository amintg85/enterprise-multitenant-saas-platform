FROM postgres:16-alpine
# The official image's gosu is built with an outdated Go toolchain; su-exec is the drop-in Alpine equivalent.
# Deleted in its own layer so that image scanners see the vulnerable binary is gone.
RUN rm /usr/local/bin/gosu
RUN apk add --no-cache su-exec && cp /sbin/su-exec /usr/local/bin/gosu
