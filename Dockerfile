FROM node:22-slim
WORKDIR /app
ENV NODE_ENV=production
COPY server.js ./server.js
COPY index.html app.css app.js app-data.js shell-copy.js wifi-copy.js wifi-transport.js sw.js manifest.webmanifest sample-preview.html ./
COPY icons/ ./icons/
COPY vendor/jsQR.js ./vendor/jsQR.js
EXPOSE 8080
CMD ["node", "server.js"]
