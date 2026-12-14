# DataFlow Console

The web console for the DataFlow Ingestion Engine. Plain HTML, CSS and JavaScript with no build step.

```
index.html       markup and the lion mascot
css/styles.css   layout and the four themes
js/app.js        API client and views
js/theme.js      theme dial
js/primer.js     guided tour
```

Spring Boot serves an identical copy from `dataflow-engine/src/main/resources/static/`. If you edit one, copy the change to the other.

To run it on its own:

```bash
cd frontend
python -m http.server 5500
```

Open `http://localhost:5500`. The console expects the API on port 8080; change that in **Settings**, and add this origin to `CORS_ALLOWED_ORIGINS` on the backend.
