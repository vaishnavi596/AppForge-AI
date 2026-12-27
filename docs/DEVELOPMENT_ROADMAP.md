# Development Roadmap

All versions below are planned milestones, not claims of completed functionality.

## V1.0 — Foundation
- Native Android app shell
- Repository structure and CI debug APK build
- Product blueprint, requirements, architecture, and security documentation
- Owner-Controlled Policy System specification
- First project registry and policy data model design

## V1.1 — GitHub and project workspace
- Secure GitHub App/OAuth connection
- Project registry and repository inspection
- Branches, diffs, commits, pull requests, and CI status
- Project-scoped audit history

## V1.2 — AI and language
- Model-provider adapter
- Coordinator and initial specialist roles
- Hindi, English, and Hinglish text interaction
- Voice input/output after provider and privacy decisions

## V1.3 — Visual Studio
- Requirements-to-screen flows
- UI concepts, preview, screenshots, and comparison
- Visual editing with reviewable diffs

## V1.4 — QA and repair
- Test orchestration and evidence reports
- Bug triage and proposed code fixes
- Requirement coverage and regression checks

## V1.5 — Server operations
- Secure server connection management
- Isolated command execution
- Approval gates, logs, backups, and monitoring

## V1.6 — Research and knowledge
- Source-backed knowledge base
- Scheduled research within owner-set budgets
- Staleness checks and isolated tool evaluation

## V2.0 — Multi-project AI factory
- End-to-end project lifecycle orchestration
- Expanded specialist agents and validated cross-project knowledge
- Release, maintenance, and rollback workflows

## 2.48.0 (15 Dec 2026) — Gemini मुख्य AI, NVIDIA दूसरा
- मालिक को Google AI Plus का 1 साल का ऑफ़र। Gemini पहले (सवाल, कोड/CI/रिपोर्ट पढ़ने का टूल-रास्ता Gemini के OpenAI-संगत endpoint से, जवाब की दूसरी जाँच, सुधार-जाँच), NVIDIA दूसरा। एक बार `primary_nv` बंद होती है (`gem_primary_set`); बाद में सेटिंग के चिप (NVIDIA/Gemini/Claude) से बदल सकते हैं। "सभी मॉडलों से तुलना" NVIDIA ही। Claude मुख्य हो तो पुराना रास्ता।
- सेटिंग में "🔎 Gemini चाबी जाँचें": चाबी चलती है या नहीं, कौन से मॉडल (Pro)। Google AI Plus खाते का ऑफ़र है; API चाबी की सीमा AI Studio के प्रोजेक्ट से तय होती है।
## भविष्य (सुधार-सूची)
- मिनी पीसी (32 GB RAM) आने पर स्थानीय मॉडल "पहली सीढ़ी" (आसान/निजी सवाल), कठिन सवाल क्लाउड को। ताकत ऐप की अपनी समझ/नियम/मेमोरी से, सिर्फ़ RAM से नहीं।

## 2.51.0 (17 Dec) — सुधार एक बार में लगाना
- चैट की नंबर-सूची के नीचे हरा बटन "✅ सुधार लगाओ"; सादे शब्द ("सुधार कर दो", "सब सुधार लगा दो"); मालिक का अपना कोड (सेटिंग → चाबियाँ → सुधार-कोड, सिर्फ़ फ़ोन के Keystore में; चैट-इतिहास में "🔑" बनकर रहता है)। "कोड 3 5" = सिर्फ़ 3 और 5 नंबर।
- असली काम GitHub पर: `.github/workflows/ai-fix.yml` + `tools/ai_fix/agent.py` (पूरा कोड पढ़ता/बदलता, असली gradle बिल्ड+टेस्ट, ≤4 जाँच, हरा होने पर ही `self/<tag>` शाखा)। ऐप उसे main में मिलाता है → CI/OTA चलते हैं। फ़ोन-वाला SelfEdit सिर्फ़ बैकअप।
- GitHub Secret (मालिक ख़ुद जोड़े): NVIDIA_API_KEY और/या GEMINI_API_KEY।
- BOT KING / TV: अभी पुराना रास्ता (वहाँ ai-fix वर्कफ़्लो नहीं); अगला कदम।

## 2.54.0 (21 Dec) — owner: "अपने पैर पर खड़ा"
- The self-edit protect list is now empty: the ai-fix agent may change SelfEdit/FixAgent/Commands/Actions/Guard/Journal too. Still denied: `.github/`, `tools/ai_fix/`, `.git/` (the runner, its permissions and secrets). Every change is still gated by build + unit tests, journalled, and undoable with "सुधार वापस लो".
- Chat shows only the result line; the long work log is kept behind the 📋 button (last_work_log) instead of being pasted after every job.
- AI rule: result first, at most 3-4 lines; steps/files read only when asked.

## 2.54.1 (21 Dec) — a green build is not proof a change was needed
- ai-fix agent: a diff that only retunes numbers (timeouts / limits / history sizes) is held back (NOT DONE) unless the request holds real evidence (error line, stack trace, HTTP code, failing test) or the owner wrote `[मालिक-आदेश]`. Prompt rule added too. Tests: tools/ai_fix/test_agent.py (Gate).
- Reverted c01c049 (history 20→10 twice, NVIDIA read timeout 100 s→45 s): invented by the chat AI, no evidence.

## 2.55.0 — एजेंट को मज़बूत किया (21 Dec)
- बाक़ी हिस्सों की क़तार GitHub पर चलती है (`queue` input + `tools/ai_fix/queue.py`); फ़ोन बंद हो तो भी चलती है, पिछला हिस्सा फ़ेल हो तो आगे रुकते हैं।
- `ai-guard.yml`: ai-fix के बाद बिल्ड फ़ेल हो तो वह कमिट ख़ुद पलटता है + `docs/LESSONS.md` में सबक + जर्नल।
- `ai-revert.yml` भी सबक लिखता है; एजेंट सबक पढ़ता है और लगभग वही अनुरोध रोकता है (`[मालिक-आदेश]` से छूट)।
- रोज़ की सीमा (`daily_max` = 10), टेस्ट-पहले नियम, बिना टेस्ट की चेतावनी।
- सूचना (नोटिफ़िकेशन) अभी नहीं बनी: ऐप खुलते ही नतीजा दिखता है।

## 2.56.0 — अपनी याद अपने-आप (21 Dec)
- हर सुधार-काम का नतीजा ऐप की याद (Notebook) में अपने-आप जुड़ता है ("सुधार-इतिहास …").
- ऑनलाइन AI का "भरोसा: ऊँचा" वाला, समय से न बँधा जवाब याद में रखा जाता है, ताकि अगली बार ऐप ख़ुद जवाब दे।

## 2.56.1
- अपने-आप याद में सिर्फ़ वही ऑनलाइन जवाब जाते हैं जिनके स्रोत (sources) हों और जो ऐप/कोड/सर्वर/सुधार के बारे में न हों ("भरोसा: ऊँचा" अकेला काफ़ी नहीं — ग़लत timeout वाले जवाब में भी यही लिखा था)।

## 2.57.0 — चैट में अंदाज़े पर रोक
- "संख्या X से Y कर दो" जैसा सुझाव अगर कोड की फ़ाइल:लाइन और कोड-पढ़ाई के बिना आए, तो ऐप उस पर "⚠ अंदाज़ा है" लिखता है और भरोसा "कम" कर देता है (`Evidence.guessedChange`)।

## 2.58.0 — पक्का ताला (चेतावनी नहीं)
- ऐप/बॉट के कोड या बदलाव (B-नंबर, सुधार, कारण, मतलब…) के बारे में जवाब तभी दिखता है जब कोड सच में पढ़ा गया हो और जवाब में फ़ाइल:लाइन का सबूत हो। वरना जवाब दिखता ही नहीं, "🔒 नहीं दे रहा" संदेश आता है (`Evidence.lockedAnswer`)।

## 2.58.1
- ताला चिपकाई रिपोर्ट/लॉग/लंबे पाठ पर नहीं लगता, सिर्फ़ छोटे असली सवाल पर (पहले ग़लती से लग गया था)।

## 2.59.0
- फ़ोन के ऑफ़लाइन AI का टूटा-फूटा जवाब (Ġà¤… वाले अक्षर) अब बाइट से वापस पढ़ा जाता है (PhoneAi.unbyte); बेकार/दोहराता जवाब दिखाया ही नहीं जाता (PhoneAi.usable)।

## 2.73.3
- "OpenRouter/Groq/NVIDIA/Gemini/Claude जुड़ा है क्या?" का जवाब ऐप ख़ुद अपनी चाबियों से देता है, चैट-AI नहीं।
- "भरोसा: ऊँचा" सिर्फ़ तब, जब कोड पढ़ा हो और जवाब में फ़ाइल:लाइन हो।
- प्लगइन/फ़ीचर वाले सवाल भी ताले में (कोड पढ़े बिना जवाब नहीं)।

## 2.73.4
- AI के नाम वाले किसी भी संदेश (लंबा चिपका पाठ भी) के साथ चैट-AI को ऐप के असली जुड़े AI की सूची दी जाती है।

## 2.73.5
- चैट-AI के जवाब से दो झूठी बातें ऐप ख़ुद काटता है: "OpenRouter जुड़ा नहीं" और "कोड बदलने को फ़ाइल जोड़ें"।

## 2.73.6 (27 Dec)
- "सुधार बाक़ी" कहने से पहले ऐप volume-king के self-edit कमिट देखता है (AppliedFix)।
- पिछले संदेश या ऐप में सेव 3 घंटे से पुरानी रिपोर्ट आधार नहीं बनती।
- "फ़ाइल जोड़ो" वाली ग़लत लाइन भी कटती है।
