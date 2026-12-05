FROM node:24.22.3-bookworm-slim
WORKDIR /app
COPY --chown=node:node package.json ./
COPY --chown=node:node src/ src/
COPY --chown=node:node data/ data/
RUN mkdir -p /var/lib/ghost && chown node:node /var/lib/ghost
USER node
ENV GHOST_DB=/var/lib/ghost/judge.sqlite
CMD ["node", "src/main.ts"]
