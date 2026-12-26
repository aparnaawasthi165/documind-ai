import { FormEvent, useCallback, useEffect, useState } from "react";
import { createRoot } from "react-dom/client";
import "./index.css";

type Doc = { id: number; name: string; size_bytes: number; status: string; error?: string; uploaded_at: string };
type Chat = { id: number; title: string };
type Msg = { role: string; content: string; sources: string };
type Source = { number: number; document: string; page: number; passage: string };

async function api<T = void>(path: string, method = "GET", body?: object): Promise<T> {
  const token = sessionStorage.getItem("token");
  const form = body instanceof FormData;
  const res = await fetch("/api" + path, {
    method,
    headers: { ...(token && { Authorization: `Bearer ${token}` }), ...(body && !form && { "Content-Type": "application/json" }) },
    body: form ? body : body && JSON.stringify(body),
  });
  if (res.status === 401 && token) { sessionStorage.clear(); location.reload(); }
  const text = await res.text();
  if (!res.ok) throw new Error((text && JSON.parse(text).detail) || "Something went wrong. Try again.");
  return (text ? JSON.parse(text) : undefined) as T;
}

function Login({ done }: { done: () => void }) {
  const [register, setRegister] = useState(false);
  const [error, setError] = useState("");
  async function submit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const data = Object.fromEntries(new FormData(e.currentTarget));
    try {
      const r = await api<{ token: string }>(`/auth/${register ? "register" : "login"}`, "POST", data);
      sessionStorage.setItem("token", r.token);
      done();
    } catch (x) { setError((x as Error).message); }
  }
  return (
    <main className="mx-auto grid min-h-screen max-w-5xl items-center gap-12 p-6 md:grid-cols-2">
      <section>
        <h1 className="text-4xl font-bold text-slate-900">Ask your PDFs. Check the page.</h1>
        <p className="mt-4 text-lg text-slate-600">DocuMind answers from your own documents and shows the passage and page behind each answer.</p>
      </section>
      <form onSubmit={submit} className="space-y-3">
        <input className="field" name="email" type="email" placeholder="Email" aria-label="Email" required />
        <input className="field" name="password" type="password" placeholder="Password (8+ characters)" aria-label="Password" minLength={8} required />
        {error && <p role="alert" className="text-red-600">{error}</p>}
        <button className="btn w-full">{register ? "Create account" : "Log in"}</button>
        <button type="button" className="text-indigo-700 underline" onClick={() => setRegister(!register)}>
          {register ? "I already have an account" : "Create an account"}
        </button>
      </form>
    </main>
  );
}

function Workspace({ logout }: { logout: () => void }) {
  const [docs, setDocs] = useState<Doc[]>([]);
  const [chats, setChats] = useState<Chat[]>([]);
  const [chat, setChat] = useState<number>();
  const [msgs, setMsgs] = useState<Msg[]>([]);
  const [question, setQuestion] = useState("");
  const [busy, setBusy] = useState("");
  const [error, setError] = useState("");

  const refresh = useCallback(async () => {
    setDocs(await api<Doc[]>("/documents"));
    setChats(await api<Chat[]>("/chats"));
  }, []);
  const run = async (label: string, work: () => Promise<void>) => {
    setBusy(label); setError("");
    try { await work(); } catch (x) { setError((x as Error).message); }
    setBusy("");
  };
  useEffect(() => { void run("Loading…", refresh); }, []);

  const open = (id: number) => run("Loading…", async () => { setChat(id); setMsgs(await api<Msg[]>(`/chats/${id}/messages`)); });
  const upload = (files: File[]) => run("Processing documents…", async () => {
    const failed: string[] = [];
    for (const f of files) {
      const form = new FormData(); form.append("file", f);
      try { await api("/documents", "POST", form); } catch (x) { failed.push(`${f.name}: ${(x as Error).message}`); }
    }
    await refresh();
    if (failed.length) throw new Error(failed.join("; "));
  });
  const send = (e: FormEvent) => { e.preventDefault(); void run("Reading your documents…", async () => {
    const id = chat ?? (await api<Chat>("/chats", "POST")).id;
    setChat(id);
    await api(`/chats/${id}/messages`, "POST", { question });
    setQuestion("");
    setMsgs(await api<Msg[]>(`/chats/${id}/messages`));
    await refresh();
  }); };
  const remove = (path: string, after?: () => void) => {
    void run("Deleting…", async () => { await api(path, "DELETE"); after?.(); await refresh(); });
  };

  return (
    <div className="flex min-h-screen flex-col text-slate-800 md:h-screen md:flex-row">
      <aside className="space-y-4 border-slate-200 bg-slate-50 p-4 md:w-80 md:overflow-y-auto md:border-r">
        <div className="flex justify-between"><b className="text-lg text-indigo-700">DocuMind AI</b><button onClick={logout}>Log out</button></div>
        <label className="btn block cursor-pointer text-center focus-within:ring-2">Upload PDFs
          <input type="file" accept=".pdf" multiple className="sr-only" disabled={!!busy}
            onChange={e => { void upload([...(e.target.files ?? [])]); e.target.value = ""; }} />
        </label>
        {!docs.length && <p className="text-slate-500">No documents yet. Upload a PDF to start asking questions.</p>}
        {docs.map(d => (
          <div key={d.id} className="flex justify-between gap-2 text-sm">
            <div className="min-w-0"><p className="truncate font-semibold">{d.name}</p>
              <p className="text-slate-500">{(d.size_bytes / 1048576).toFixed(1)} MB, {new Date(d.uploaded_at).toLocaleDateString()}, {d.status.toLowerCase()}</p>
              {d.error && <p className="text-red-600">{d.error}</p>}</div>
            <button disabled={!!busy} onClick={() => remove(`/documents/${d.id}`)}>Delete</button>
          </div>
        ))}
        <button className="font-semibold text-indigo-700" onClick={() => { setChat(undefined); setMsgs([]); }}>New chat</button>
        {chats.map(c => (
          <div key={c.id} className="flex justify-between gap-2 text-sm">
            <button className={`truncate ${c.id === chat ? "font-bold" : ""}`} onClick={() => open(c.id)}>{c.title}</button>
            <button disabled={!!busy} onClick={() => remove(`/chats/${c.id}`, () => { if (c.id === chat) { setChat(undefined); setMsgs([]); } })}>Delete</button>
          </div>
        ))}
      </aside>
      <main className="flex flex-1 flex-col p-4">
        <div className="flex-1 space-y-4 overflow-y-auto">
          {!msgs.length && <p className="mt-20 text-center text-slate-500">Ask a question about your documents.</p>}
          {msgs.map((m, i) => (
            <div key={i} className={`max-w-2xl rounded-xl p-4 ${m.role === "user" ? "ml-auto bg-indigo-600 text-white" : "bg-violet-50"}`}>
              <p className="whitespace-pre-wrap">{m.content}</p>
              {(JSON.parse(m.sources) as Source[]).map(s => (
                <details key={s.number} className="mt-2 border-l-4 border-violet-400 bg-white p-2 text-sm">
                  <summary>[{s.number}] {s.document}, page {s.page}</summary>
                  <p className="mt-1 font-serif">{s.passage}</p>
                </details>
              ))}
            </div>
          ))}
        </div>
        <p role="status" className={error ? "text-red-600" : "text-slate-500"}>{error || busy}</p>
        <form onSubmit={send} className="flex gap-2">
          <input className="field" value={question} onChange={e => setQuestion(e.target.value)} placeholder="Ask about your documents" aria-label="Question" maxLength={2000} required />
          <button className="btn" disabled={!!busy}>Send</button>
        </form>
      </main>
    </div>
  );
}

function App() {
  const [signedIn, setSignedIn] = useState(!!sessionStorage.getItem("token"));
  return signedIn ? <Workspace logout={() => { sessionStorage.clear(); setSignedIn(false); }} /> : <Login done={() => setSignedIn(true)} />;
}
createRoot(document.getElementById("root")!).render(<App />);
