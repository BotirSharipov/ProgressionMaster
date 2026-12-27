FROM node:24-alpine
WORKDIR /app
COPY package.json fields.json ./
COPY src ./src
USER node
ENV HOST=0.0.0.0 PORT=8787
EXPOSE 8787
CMD ["node", "src/server.mjs"]
