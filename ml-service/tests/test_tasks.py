from eval.synthetic import tasks


def _req(history, items):
    return {"history": history, "items": items}


def test_priority_needs_enough_examples(client):
    r = client.post("/v1/predict/task-priority", json=_req(tasks(10), [{"title": "Pay bill"}])).json()
    assert r["status"] == "INSUFFICIENT_DATA" and r["predictions"] == [] and r["metrics"] is None
    assert "30" in r["reason"]


def test_priority_learns_the_users_own_pattern(client):
    items = [{"title": "Pay electricity bill", "dueInDays": 1}, {"title": "Read a novel"}]
    r = client.post("/v1/predict/task-priority", json=_req(tasks(200, seed=1), items)).json()
    assert r["status"] == "TRAINED", r
    assert r["metrics"]["accuracy"] > r["metrics"]["baselineAccuracy"] + 0.03
    assert [p["priority"] for p in r["predictions"]] == [1, 4]
    assert all(0 < p["confidence"] <= 1 for p in r["predictions"])


def test_priority_refuses_when_it_cannot_beat_the_baseline(client):
    r = client.post("/v1/predict/task-priority",
                    json=_req(tasks(200, seed=2, random_labels=True), [{"title": "Pay bill"}])).json()
    assert r["status"] == "BELOW_BASELINE" and r["predictions"] == []
    assert r["metrics"] is not None  # the evidence is still reported


def test_single_priority_users_get_no_model(client):
    history = [dict(t, priority=3) for t in tasks(60)]
    r = client.post("/v1/predict/task-priority", json=_req(history, [{"title": "x"}])).json()
    assert r["status"] == "INSUFFICIENT_DATA"


def test_predictions_are_deterministic_and_cached(client):
    body = _req(tasks(120, seed=3), [{"title": "Submit project report"}])
    first = client.post("/v1/predict/task-priority", json=body).json()
    second = client.post("/v1/predict/task-priority", json=body).json()
    assert first == second
    from app.models.cache import CACHE
    assert CACHE.hits >= 1 and CACHE.misses >= 1
    assert "cache" not in client.get("/v1/models").json()  # no hint about what others sent


def test_duration_gate_rejects_users_whose_estimates_never_vary(client):
    # Audit finding: with identical estimates the baseline is perfect, and "0 beats 0" used to pass.
    history = [dict(t, estimatedMinutes=30) for t in tasks(60, seed=6)]
    r = client.post("/v1/predict/task-duration", json=_req(history, [{"title": "x"}])).json()
    assert r["status"] == "BELOW_BASELINE" and r["predictions"] == []


def test_duration_suggestions_stay_within_the_users_own_range():
    from app.models.duration import nice_minutes
    assert nice_minutes(7, 7, 7) == 7 and nice_minutes(1, 1, 3) == 1 and nice_minutes(1000, 10, 480) == 480
    assert nice_minutes(28, 5, 120) == 30


def test_repeated_titles_cannot_inflate_held_out_scores(client):
    # The same few titles over and over: grouped folds keep identical titles out of the test fold.
    history = [{"title": "Daily standup", "priority": 2}] * 20 + [{"title": "Gym", "priority": 3}] * 20
    r = client.post("/v1/predict/task-priority", json=_req(history, [{"title": "Gym"}])).json()
    assert r["status"] == "INSUFFICIENT_DATA"


def test_duration_learns_and_rounds_to_friendly_values(client):
    items = [{"title": "File income tax return"}, {"title": "Water the plants"}]
    r = client.post("/v1/predict/task-duration", json=_req(tasks(200, seed=4), items)).json()
    assert r["status"] == "TRAINED", r
    assert r["metrics"]["maeMinutes"] < r["metrics"]["baselineMaeMinutes"]
    long, short = (p["minutes"] for p in r["predictions"])
    assert long >= 60 and short <= 20
    assert long % 5 == 0 and short % 5 == 0


def test_duration_needs_estimates(client):
    history = [dict(t, estimatedMinutes=None) for t in tasks(100)]
    r = client.post("/v1/predict/task-duration", json=_req(history, [{"title": "x"}])).json()
    assert r["status"] == "INSUFFICIENT_DATA" and r["trainedOn"] == 0


def test_titles_in_any_script_are_accepted(client):
    history = tasks(60, seed=5) + [{"title": "அம்மாவை அழை", "priority": 3}, {"title": "बिजली बिल भरो", "priority": 1}]
    r = client.post("/v1/predict/task-priority", json=_req(history, [{"title": "बिजली बिल"}]))
    assert r.status_code == 200
