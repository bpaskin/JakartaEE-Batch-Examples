#!/usr/bin/env python3
"""Exercise both jobs through the REST API on a running Liberty server."""
import argparse
import json
import time
import urllib.error
import urllib.parse
import urllib.request
from datetime import datetime


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--url", default="http://localhost:9081/jakartaBatchExample/api")
    args = parser.parse_args()
    base = args.url.rstrip("/")

    def request(method, path):
        req = urllib.request.Request(base + path, method=method)
        try:
            response = urllib.request.urlopen(req, timeout=10)
        except urllib.error.HTTPError as error:
            response = error
        with response:
            return response.status, response.headers, json.load(response)

    def accepted(path, job_name):
        status, headers, body = request("POST", path)
        assert status == 202, (status, body)
        execution_id = body["executionId"]
        assert body["jobName"] == job_name, body
        assert headers["Location"] == body["statusUrl"] == f"{base}/jobs/{execution_id}", body
        return execution_id

    def job_status(execution_id):
        status, _, result = request("GET", f"/jobs/{execution_id}")
        assert status == 200, (status, result)
        return result

    def wait_for(execution_id, predicate):
        deadline = time.monotonic() + 20
        while True:
            result = job_status(execution_id)
            if predicate(result):
                return result
            assert not result["finished"] and time.monotonic() < deadline, result
            time.sleep(0.1)

    greeting_id = accepted("/jobs/greeting/start?name=SmokeTest&count=3", "greetingJob")
    greeting = wait_for(greeting_id, lambda result: result["finished"])
    assert greeting["batchStatus"] == "COMPLETED", greeting
    assert greeting["exitStatus"] == "Greeted SmokeTest 3 time(s).", greeting
    assert greeting["parameters"] == {"name": "SmokeTest", "count": "3"}, greeting
    assert greeting["startTime"] and greeting["endTime"], greeting
    greeting_steps = {step["stepName"]: step for step in greeting["steps"]}
    step_order = ("prepareGreeting", "greet", "summarizeGreeting")
    assert set(greeting_steps) == set(step_order), greeting
    assert all(step["batchStatus"] == "COMPLETED" for step in greeting_steps.values()), greeting
    for previous, following in zip(step_order, step_order[1:]):
        previous_end = datetime.fromisoformat(greeting_steps[previous]["endTime"].replace("Z", "+00:00"))
        following_start = datetime.fromisoformat(greeting_steps[following]["startTime"].replace("Z", "+00:00"))
        assert previous_end <= following_start, greeting
    print("PASS all three greeting batchlets completed in order with the expected result")

    chunk_id = accepted("/jobs/chunk/start?count=9", "numberChunkJob")
    chunk = wait_for(chunk_id, lambda result: result["finished"])
    assert chunk["batchStatus"] == "COMPLETED" and chunk["parameters"] == {"count": "9"}, chunk
    assert {step["stepName"] for step in chunk["steps"]} == {"squareNumbers", "cubeNumbers"}, chunk
    for step in chunk["steps"]:
        assert step["batchStatus"] == "COMPLETED", step
        assert step["metrics"]["READ_COUNT"] == step["metrics"]["WRITE_COUNT"] == 9, step
        assert step["metrics"]["COMMIT_COUNT"] >= 3, step
    print("PASS both chunk flows processed all items across multiple chunks")

    for job, job_name, other_job, expected_step_statuses in (
        ("greeting", "greetingJob", "chunk", {"prepareGreeting": "COMPLETED", "greet": "STOPPED"}),
        ("chunk", "numberChunkJob", "greeting", {"squareNumbers": "STOPPED", "cubeNumbers": "STOPPED"}),
    ):
        active_steps = {name for name, status in expected_step_statuses.items() if status == "STOPPED"}
        execution_id = accepted(f"/jobs/{job}/start?count=100", job_name)
        wait_for(execution_id, lambda result: {
            step["stepName"] for step in result["steps"] if step["batchStatus"] == "STARTED"
        } == active_steps)
        status, _, body = request("POST", f"/jobs/{other_job}/{execution_id}/stop")
        assert status == 404 and "error" in body, (status, body)

        stop_path = f"/jobs/{job}/{execution_id}/stop"
        assert accepted(stop_path, job_name) == execution_id
        stopped = wait_for(execution_id, lambda result: result["finished"])
        assert stopped["batchStatus"] == "STOPPED", stopped
        step_statuses = {step["stepName"]: step["batchStatus"] for step in stopped["steps"]}
        assert step_statuses == expected_step_statuses, stopped
        status, _, body = request("POST", stop_path)
        assert status == 409 and "error" in body, (status, body)
        print(f"PASS {job} stopped through its own endpoint and rejected a stop after finishing")

    for path in ("/jobs/greeting/start", "/jobs/chunk/start"):
        for query in ("count=0", "count=101", "count=abc"):
            status, _, body = request("POST", f"{path}?{query}")
            assert status == 400 and "error" in body, (path, status, body)
    for name in ("", "x" * 81, urllib.parse.quote("bad\nname")):
        status, _, body = request("POST", f"/jobs/greeting/start?name={name}")
        assert status == 400 and "error" in body, (status, body)
    print("PASS invalid counts and names return HTTP 400")

    missing_id = 9223372036854775807
    for method, path in (
        ("GET", f"/jobs/{missing_id}"),
        ("POST", f"/jobs/greeting/{missing_id}/stop"),
        ("POST", f"/jobs/chunk/{missing_id}/stop"),
    ):
        status, _, body = request(method, path)
        assert status == 404 and "error" in body, (status, body)
    print("PASS unknown execution IDs return HTTP 404")

    default_greeting_id = accepted("/jobs", "greetingJob")
    assert default_greeting_id != greeting_id
    assert job_status(default_greeting_id)["parameters"] == {"name": "World", "count": "5"}
    default_chunk_id = accepted("/jobs/chunk/start", "numberChunkJob")
    assert default_chunk_id != chunk_id
    assert job_status(default_chunk_id)["parameters"] == {"count": "12"}
    print("PASS omitted parameters use defaults and the original start endpoint still works")
    print("All checks passed.")


if __name__ == "__main__":
    main()
