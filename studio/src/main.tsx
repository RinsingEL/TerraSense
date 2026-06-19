import React, { useCallback, useEffect, useMemo, useState } from "react";
import { createRoot } from "react-dom/client";
import {
  BadgeCheck,
  BookOpen,
  Bot,
  Boxes,
  Check,
  CopyCheck,
  FileJson,
  Image as ImageIcon,
  Loader2,
  Plus,
  RefreshCcw,
  Save,
  Search,
  SlidersHorizontal,
  Sparkles,
  Wand2,
  X
} from "lucide-react";
import "./styles.css";

type VocabType = "function" | "style" | "placement" | "usage" | "template_role" | "quality";
type AiMode = "mock" | "kimi_vision";
type ReviewState = "pending" | "approved" | "rejected" | "needs_review";
type TermStatus = "proposed" | "approved" | "deprecated" | "merged";

type ManifestEntry = {
  structure_id: string;
  safe_structure_id: string;
  sample_type: string;
  state: string;
  paths: {
    data?: string;
    scan_config?: string;
    screenshots?: string[];
    review?: string;
  };
  error?: string | null;
};

type StructureSummary = ManifestEntry & {
  review_state: ReviewState;
  ai_suggestion_mode: AiMode | null;
  ai_suggestion_updated_at: string | null;
  updated_at: string | null;
};

type StructureDetail = {
  manifest_entry: ManifestEntry;
  data: Record<string, unknown> | null;
  scan_config: Record<string, unknown> | null;
  review: Review;
  ai_suggestion: AiSuggestion | null;
  screenshots: { path: string; url: string; exists: boolean }[];
};

type VocabularyTerm = {
  term_id: string;
  vocab_type: VocabType;
  label: string;
  aliases: string[];
  status: TermStatus;
  description: string;
  merge_into: string | null;
  updated_at: string;
};

type Vocabulary = {
  version: number;
  updated_at: string;
  terms: VocabularyTerm[];
};

type Review = {
  review_state: ReviewState;
  reviewer: string;
  manual_override: boolean;
  curation: Record<VocabType, string[]>;
  vocabulary_refs: { vocab_type: VocabType; term_id: string; label: string; status: TermStatus }[];
  manual_notes: string;
  updated_at: string | null;
};

type AiSuggestionItem = {
  term_id: string;
  label: string;
  status: TermStatus;
  confidence: number;
  evidence: string;
  source_label: string;
};

type AiSuggestion = {
  mode: AiMode;
  model: string;
  created_at: string;
  inputs: Record<string, unknown>;
  suggested_curation: Record<VocabType, AiSuggestionItem[]>;
  confidence: Record<string, number>;
  evidence: { type: string; text: string }[];
  warnings: string[];
};

type AiJob = {
  job_id: string;
  status: string;
  mode: AiMode;
  target: string;
  workspace_path: string;
  total: number;
  completed_count: number;
  failed_count: number;
  completed: { safe_structure_id: string; path: string; created_at: string }[];
  failed: { safe_structure_id: string; error: string }[];
  current: string | null;
  errors: string[];
  created_at: string;
  started_at: string | null;
  completed_at: string | null;
};

type CameraAngle = {
  id?: string;
  label?: string;
  file?: string;
};

type WorkspaceSummary = {
  workspace_root: string;
  manifest: {
    status: string;
    run_id?: string;
    updated_at?: string;
    errors?: unknown[];
  };
  vocabulary_summary: {
    term_count: number;
    updated_at: string;
  };
};

const VOCAB_TYPES: { id: VocabType; label: string }[] = [
  { id: "function", label: "功能" },
  { id: "style", label: "风格" },
  { id: "placement", label: "摆放" },
  { id: "usage", label: "用途" },
  { id: "template_role", label: "模板角色" },
  { id: "quality", label: "质量" }
];

const REVIEW_STATES: { id: ReviewState; label: string }[] = [
  { id: "pending", label: "待审" },
  { id: "approved", label: "通过" },
  { id: "rejected", label: "废弃" },
  { id: "needs_review", label: "复核" }
];

const emptyCuration = makeTypeRecord<string>();

function App() {
  const [workspace, setWorkspace] = useState<WorkspaceSummary | null>(null);
  const [structures, setStructures] = useState<StructureSummary[]>([]);
  const [vocabulary, setVocabulary] = useState<Vocabulary | null>(null);
  const [selectedId, setSelectedId] = useState<string>("");
  const [detail, setDetail] = useState<StructureDetail | null>(null);
  const [draftReview, setDraftReview] = useState<Review | null>(null);
  const [stateFilter, setStateFilter] = useState<ReviewState | "all">("all");
  const [query, setQuery] = useState("");
  const [activeShot, setActiveShot] = useState(0);
  const [activeJson, setActiveJson] = useState<"data" | "scan_config">("data");
  const [newTerm, setNewTerm] = useState<{ vocab_type: VocabType; label: string }>({ vocab_type: "function", label: "" });
  const [saving, setSaving] = useState(false);
  const [aiBusy, setAiBusy] = useState<AiMode | "">("");
  const [batchBusy, setBatchBusy] = useState<AiMode | "">("");
  const [batchJob, setBatchJob] = useState<AiJob | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string>("");

  const refresh = useCallback(async () => {
    setError("");
    setLoading(true);
    try {
      const [workspaceValue, structureValue, vocabularyValue] = await Promise.all([
        fetchJson<WorkspaceSummary>("/api/workspace"),
        fetchJson<{ structures: StructureSummary[] }>("/api/structures"),
        fetchJson<Vocabulary>("/api/vocabulary")
      ]);
      setWorkspace(workspaceValue);
      setStructures(structureValue.structures);
      setVocabulary(vocabularyValue);
      setSelectedId((current) => current || structureValue.structures[0]?.safe_structure_id || "");
    } catch (err) {
      setError(err instanceof Error ? err.message : String(err));
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void refresh();
  }, [refresh]);

  useEffect(() => {
    if (!selectedId) return;
    setError("");
    fetchJson<StructureDetail>(`/api/structures/${encodeURIComponent(selectedId)}`)
      .then((value) => {
        setDetail(value);
        setDraftReview(normalizeDraftReview(value.review));
        setActiveShot(0);
      })
      .catch((err) => setError(err instanceof Error ? err.message : String(err)));
  }, [selectedId]);

  useEffect(() => {
    if (!batchJob || ["completed", "completed_with_errors", "failed", "cancelled"].includes(batchJob.status)) {
      setBatchBusy("");
      return;
    }
    const timer = window.setTimeout(() => {
      fetchJson<AiJob>(`/api/ai-suggestions/jobs/${encodeURIComponent(batchJob.job_id)}`)
        .then((value) => {
          setBatchJob(value);
          if (["completed", "completed_with_errors", "failed", "cancelled"].includes(value.status)) {
            setBatchBusy("");
            void refresh();
            if (selectedId) {
              fetchJson<StructureDetail>(`/api/structures/${encodeURIComponent(selectedId)}`).then(setDetail).catch(() => {});
            }
          }
        })
        .catch((err) => {
          setBatchBusy("");
          setError(err instanceof Error ? err.message : String(err));
        });
    }, 800);
    return () => window.clearTimeout(timer);
  }, [batchJob, refresh, selectedId]);

  const selectedSummary = structures.find((item) => item.safe_structure_id === selectedId) || null;
  const filteredStructures = useMemo(() => {
    const lowerQuery = query.trim().toLowerCase();
    return structures.filter((item) => {
      const stateOk = stateFilter === "all" || item.review_state === stateFilter;
      const queryOk = !lowerQuery
        || item.structure_id.toLowerCase().includes(lowerQuery)
        || item.sample_type.toLowerCase().includes(lowerQuery);
      return stateOk && queryOk;
    });
  }, [structures, query, stateFilter]);

  const termsByType = useMemo(() => {
    const groups = makeTypeRecord<VocabularyTerm>();
    for (const term of vocabulary?.terms || []) {
      groups[term.vocab_type].push(term);
    }
    return groups;
  }, [vocabulary]);

  const saveReview = async () => {
    if (!selectedId || !draftReview) return;
    setSaving(true);
    setError("");
    try {
      const response = await fetchJson<{ review: Review }>(`/api/structures/${encodeURIComponent(selectedId)}`, {
        method: "PUT",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(draftReview)
      });
      setDraftReview(normalizeDraftReview(response.review));
      await refresh();
      const updatedDetail = await fetchJson<StructureDetail>(`/api/structures/${encodeURIComponent(selectedId)}`);
      setDetail(updatedDetail);
      setDraftReview(normalizeDraftReview(updatedDetail.review));
    } catch (err) {
      setError(err instanceof Error ? err.message : String(err));
    } finally {
      setSaving(false);
    }
  };

  const createTerm = async () => {
    const label = newTerm.label.trim();
    if (!label) return;
    setError("");
    try {
      const response = await fetchJson<{ vocabulary: Vocabulary; term: VocabularyTerm }>("/api/vocabulary/terms", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          vocab_type: newTerm.vocab_type,
          label,
          aliases: [],
          description: ""
        })
      });
      setVocabulary(response.vocabulary);
      setNewTerm((current) => ({ ...current, label: "" }));
      toggleTerm(newTerm.vocab_type, response.term.term_id, true);
    } catch (err) {
      setError(err instanceof Error ? err.message : String(err));
    }
  };

  const runSingleAi = async (mode: AiMode) => {
    if (!selectedId) return;
    setAiBusy(mode);
    setError("");
    try {
      const response = await fetchJson<{ ai_suggestion: AiSuggestion }>(`/api/structures/${encodeURIComponent(selectedId)}/ai-suggestion`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ mode })
      });
      setDetail((current) => current ? { ...current, ai_suggestion: response.ai_suggestion } : current);
      const vocabularyValue = await fetchJson<Vocabulary>("/api/vocabulary");
      setVocabulary(vocabularyValue);
      await refresh();
    } catch (err) {
      setError(err instanceof Error ? err.message : String(err));
    } finally {
      setAiBusy("");
    }
  };

  const runBatchAi = async (mode: AiMode) => {
    setBatchBusy(mode);
    setError("");
    try {
      const response = await fetchJson<AiJob>("/api/ai-suggestions/batch", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ mode, target: "all", concurrency: 1 })
      });
      setBatchJob(response);
    } catch (err) {
      setBatchBusy("");
      setError(err instanceof Error ? err.message : String(err));
    }
  };

  const adoptAiSuggestion = () => {
    const suggestion = detail?.ai_suggestion;
    if (!suggestion) return;
    setDraftReview((current) => {
      if (!current) return current;
      const nextCuration = { ...current.curation };
      for (const type of VOCAB_TYPES) {
        nextCuration[type.id] = suggestion.suggested_curation[type.id]?.map((item) => item.term_id) || [];
      }
      return {
        ...current,
        curation: nextCuration
      };
    });
  };

  const toggleTerm = (type: VocabType, termId: string, forceOn?: boolean) => {
    setDraftReview((current) => {
      if (!current) return current;
      const selected = new Set(current.curation[type] || []);
      const shouldSelect = forceOn ?? !selected.has(termId);
      if (shouldSelect) selected.add(termId);
      else selected.delete(termId);
      return {
        ...current,
        curation: {
          ...current.curation,
          [type]: [...selected]
        }
      };
    });
  };

  const setReviewState = (reviewState: ReviewState) => {
    setDraftReview((current) => current ? { ...current, review_state: reviewState } : current);
  };

  const setNotes = (manualNotes: string) => {
    setDraftReview((current) => current ? { ...current, manual_notes: manualNotes } : current);
  };

  const jsonValue = activeJson === "data" ? detail?.data : detail?.scan_config;
  const paletteCount = countObjectKeys(detail?.data?.palette);
  const jigsawCount = Array.isArray(detail?.data?.jigsaw_points) ? detail?.data?.jigsaw_points.length : 0;
  const connectorCount = Array.isArray(detail?.data?.connectors) ? detail?.data?.connectors.length : 0;

  return (
    <main className="studio-shell">
      <section className="panel structure-panel">
        <header className="panel-header">
          <div>
            <h1>TerraSense Studio</h1>
            <p>{workspace?.manifest.status || "loading"} · {structures.length} structures</p>
          </div>
          <button className="icon-button" onClick={() => void refresh()} title="刷新">
            <RefreshCcw size={18} />
          </button>
        </header>

        <label className="search-box">
          <Search size={16} />
          <input value={query} onChange={(event) => setQuery(event.target.value)} placeholder="搜索结构或类型" />
        </label>

        <div className="state-tabs">
          <button className={stateFilter === "all" ? "active" : ""} onClick={() => setStateFilter("all")}>全部</button>
          {REVIEW_STATES.map((state) => (
            <button key={state.id} className={stateFilter === state.id ? "active" : ""} onClick={() => setStateFilter(state.id)}>
              {state.label}
            </button>
          ))}
        </div>

        <div className="structure-list">
          {loading && <div className="empty"><Loader2 className="spin" size={18} /> 读取中</div>}
          {!loading && filteredStructures.map((item) => (
            <button
              key={item.safe_structure_id}
              className={`structure-row ${selectedId === item.safe_structure_id ? "selected" : ""}`}
              onClick={() => setSelectedId(item.safe_structure_id)}
            >
              <span className="row-title">{item.structure_id}</span>
              <span className="row-meta">
                {item.sample_type} · {labelForState(item.review_state)}
                {item.ai_suggestion_mode ? ` · AI ${item.ai_suggestion_mode}` : ""}
              </span>
            </button>
          ))}
        </div>

        <footer className="workspace-footer">
          <span>{workspace?.workspace_root || "workspace"}</span>
        </footer>
      </section>

      <section className="panel preview-panel">
        <header className="panel-header">
          <div>
            <h2>{selectedSummary?.structure_id || "未选择结构"}</h2>
            <p>{selectedSummary?.sample_type || ""}</p>
          </div>
          <div className="header-pills">
            <span><Boxes size={14} /> palette {paletteCount}</span>
            <span><SlidersHorizontal size={14} /> jigsaw {jigsawCount}</span>
            <span><BadgeCheck size={14} /> connector {connectorCount}</span>
          </div>
        </header>

        {error && <div className="error-banner">{error}</div>}

        <div className="screenshot-tabs">
          {detail?.screenshots.map((shot, index) => (
            <button key={shot.path} className={activeShot === index ? "active" : ""} onClick={() => setActiveShot(index)}>
              <ImageIcon size={15} /> {labelForScreenshot(detail.scan_config, shot.path, index)}
            </button>
          ))}
        </div>

        <div className="image-stage">
          {detail?.screenshots[activeShot]?.exists ? (
            <img src={detail.screenshots[activeShot].url} alt={detail.screenshots[activeShot].path} />
          ) : (
            <div className="empty">暂无截图</div>
          )}
        </div>

        <div className="json-tabs">
          <button className={activeJson === "data" ? "active" : ""} onClick={() => setActiveJson("data")}><FileJson size={15} /> data.json</button>
          <button className={activeJson === "scan_config" ? "active" : ""} onClick={() => setActiveJson("scan_config")}><BookOpen size={15} /> scan_config.json</button>
        </div>
        <pre className="json-view">{JSON.stringify(jsonValue || {}, null, 2)}</pre>
      </section>

      <section className="panel review-panel">
        <header className="panel-header">
          <div>
            <h2>人工审核</h2>
            <p>{draftReview?.updated_at || "尚未保存"}</p>
          </div>
          <button className="primary-button" onClick={() => void saveReview()} disabled={!draftReview || saving}>
            {saving ? <Loader2 className="spin" size={16} /> : <Save size={16} />}
            保存
          </button>
        </header>

        <div className="review-state-grid">
          {REVIEW_STATES.map((state) => (
            <button key={state.id} className={draftReview?.review_state === state.id ? "active" : ""} onClick={() => setReviewState(state.id)}>
              {state.label}
            </button>
          ))}
        </div>

        <section className="ai-box">
          <div className="ai-toolbar">
            <button onClick={() => void runSingleAi("mock")} disabled={!selectedId || !!aiBusy}>
              {aiBusy === "mock" ? <Loader2 className="spin" size={15} /> : <Wand2 size={15} />}
              Mock 初标
            </button>
            <button onClick={() => void runSingleAi("kimi_vision")} disabled={!selectedId || !!aiBusy}>
              {aiBusy === "kimi_vision" ? <Loader2 className="spin" size={15} /> : <Sparkles size={15} />}
              Kimi 初标
            </button>
          </div>

          <div className="ai-toolbar">
            <button onClick={() => void runBatchAi("mock")} disabled={!!batchBusy}>
              {batchBusy === "mock" ? <Loader2 className="spin" size={15} /> : <Bot size={15} />}
              批量 Mock
            </button>
            <button onClick={() => void runBatchAi("kimi_vision")} disabled={!!batchBusy}>
              {batchBusy === "kimi_vision" ? <Loader2 className="spin" size={15} /> : <Sparkles size={15} />}
              批量 Kimi
            </button>
          </div>

          {batchJob && (
            <div className="ai-job">
              <span>{batchJob.status}</span>
              <span>{batchJob.completed_count}/{batchJob.total}</span>
              {batchJob.failed_count > 0 && <span>{batchJob.failed_count} failed</span>}
            </div>
          )}

          {detail?.ai_suggestion ? (
            <div className="ai-suggestion">
              <div className="ai-suggestion-head">
                <div>
                  <strong>{detail.ai_suggestion.mode}</strong>
                  <span>{detail.ai_suggestion.model}</span>
                </div>
                <button className="secondary-button" onClick={adoptAiSuggestion}>
                  <CopyCheck size={15} />
                  采纳 AI 建议
                </button>
              </div>

              <div className="ai-term-groups">
                {VOCAB_TYPES.map((type) => {
                  const items = detail.ai_suggestion?.suggested_curation[type.id] || [];
                  if (!items.length) return null;
                  return (
                    <section key={type.id} className="ai-term-group">
                      <h3>{type.label}</h3>
                      <div className="ai-chip-list">
                        {items.map((item) => (
                          <span key={`${type.id}-${item.term_id}`} className="ai-chip">
                            {item.label}
                            <em>{Math.round(item.confidence * 100)}%</em>
                          </span>
                        ))}
                      </div>
                    </section>
                  );
                })}
              </div>

              {detail.ai_suggestion.evidence.length > 0 && (
                <div className="ai-evidence">
                  {detail.ai_suggestion.evidence.slice(0, 4).map((item, index) => (
                    <p key={`${item.type}-${index}`}><strong>{item.type}</strong> {item.text}</p>
                  ))}
                </div>
              )}

              {detail.ai_suggestion.warnings.length > 0 && (
                <div className="ai-warnings">
                  {detail.ai_suggestion.warnings.map((warning) => <p key={warning}>{warning}</p>)}
                </div>
              )}
            </div>
          ) : (
            <div className="ai-empty">暂无 AI 初标</div>
          )}
        </section>

        <div className="term-create">
          <select value={newTerm.vocab_type} onChange={(event) => setNewTerm({ ...newTerm, vocab_type: event.target.value as VocabType })}>
            {VOCAB_TYPES.map((type) => <option key={type.id} value={type.id}>{type.label}</option>)}
          </select>
          <input value={newTerm.label} onChange={(event) => setNewTerm({ ...newTerm, label: event.target.value })} placeholder="新增动态词条" />
          <button className="icon-button" onClick={() => void createTerm()} title="新增词条"><Plus size={18} /></button>
        </div>

        <div className="term-groups">
          {VOCAB_TYPES.map((type) => (
            <section key={type.id} className="term-group">
              <h3>{type.label}</h3>
              <div className="term-list">
                {termsByType[type.id].map((termValue) => {
                  const selected = draftReview?.curation[type.id]?.includes(termValue.term_id) || false;
                  return (
                    <button key={termValue.term_id} className={`term-chip ${selected ? "selected" : ""}`} onClick={() => toggleTerm(type.id, termValue.term_id)}>
                      {selected ? <Check size={13} /> : <Plus size={13} />}
                      <span>{termValue.label}</span>
                      {termValue.status === "proposed" && <em>new</em>}
                    </button>
                  );
                })}
              </div>
            </section>
          ))}
        </div>

        <label className="notes-box">
          <span>备注</span>
          <textarea value={draftReview?.manual_notes || ""} onChange={(event) => setNotes(event.target.value)} placeholder="人工判断、问题、后续处理建议" />
        </label>

        <div className="review-footer">
          <span>{draftReview?.manual_override ? "manual override" : "auto"}</span>
          <span><X size={13} /> AI suggestion is draft</span>
        </div>
      </section>
    </main>
  );
}

function normalizeDraftReview(review: Review): Review {
  return {
    review_state: review.review_state || "pending",
    reviewer: review.reviewer || "local_reviewer",
    manual_override: true,
    curation: { ...emptyCuration, ...review.curation },
    vocabulary_refs: review.vocabulary_refs || [],
    manual_notes: review.manual_notes || "",
    updated_at: review.updated_at || null
  };
}

function makeTypeRecord<T>(): Record<VocabType, T[]> {
  return {
    function: [],
    style: [],
    placement: [],
    usage: [],
    template_role: [],
    quality: []
  };
}

async function fetchJson<T>(url: string, init?: RequestInit): Promise<T> {
  const response = await fetch(url, init);
  if (!response.ok) {
    const text = await response.text();
    throw new Error(text || `${response.status} ${response.statusText}`);
  }
  return response.json() as Promise<T>;
}

function labelForState(state: ReviewState) {
  return REVIEW_STATES.find((item) => item.id === state)?.label || state;
}

function countObjectKeys(value: unknown) {
  return value && typeof value === "object" && !Array.isArray(value) ? Object.keys(value).length : 0;
}

function labelForScreenshot(scanConfig: Record<string, unknown> | null, shotPath: string, index: number) {
  const angles = ((scanConfig?.camera as { angles?: CameraAngle[] } | undefined)?.angles || []);
  const relativeShotPath = shotPath.split("/screenshots/")[1];
  const match = angles.find((angle) => {
    const file = angle.file || "";
    return file === shotPath || file === `screenshots/${relativeShotPath}` || file.endsWith(`/${relativeShotPath}`);
  });
  return match?.label || match?.id || `angle ${String(index + 1).padStart(2, "0")}`;
}

createRoot(document.getElementById("root") as HTMLElement).render(
  <React.StrictMode>
    <App />
  </React.StrictMode>
);
