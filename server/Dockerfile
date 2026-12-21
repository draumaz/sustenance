FROM golang:1.24-alpine AS builder

WORKDIR /src
COPY go.mod go.sum ./
RUN go mod download
COPY *.go ./
COPY web ./web
RUN CGO_ENABLED=0 GOOS=linux go build -trimpath -ldflags="-s -w" -o /out/sustenance-server .

FROM alpine:3.21

RUN adduser -D -u 10001 sustenance && mkdir -p /data && chown sustenance:sustenance /data
COPY --from=builder /out/sustenance-server /usr/local/bin/sustenance-server

USER sustenance
ENV SUSTENANCE_PORT=8080 \
    SUSTENANCE_DB_PATH=/data/sustenance.db

VOLUME ["/data"]
EXPOSE 8080

HEALTHCHECK --interval=30s --timeout=5s --start-period=5s --retries=3 \
    CMD wget -q -O - http://127.0.0.1:${SUSTENANCE_PORT}/health >/dev/null 2>&1 || exit 1

ENTRYPOINT ["/usr/local/bin/sustenance-server"]
