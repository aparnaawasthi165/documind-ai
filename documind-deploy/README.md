# DocuMind AI
Needs Java 21, Maven, Node 22, Docker and a Gemini API key.

    docker compose up -d
    export GEMINI_API_KEY=your-key
    export JWT_SECRET=$(openssl rand -hex 32)
    cd backend && mvn spring-boot:run
    # second terminal
    cd frontend && npm install && npm run dev

Open http://localhost:5173. Upgrading from phase 1 deletes its uploaded documents.
