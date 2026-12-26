from mem0_cli_utils.redact_key import redact_key
from mem0_cli_utils.sanitize_agent_data import sanitize_agent_data

def test_redact_key_boundaries():
    assert redact_key("") == "(not set)"
    assert redact_key("abc") == "ab***"
    assert redact_key("12345678") == "12***"
    assert redact_key("m0-abcdefgh12345678") == "m0-a...5678"

def test_projection_keeps_only_selected_search_fields():
    rows=[{"id":"1","memory":"x","score":0.8,"secret":"drop","metadata":{"k":"v"}}]
    assert sanitize_agent_data("search",rows) == [{"id":"1","memory":"x","score":0.8}]

def test_projection_handles_pending_add_and_event_status():
    assert sanitize_agent_data("add",{"status":"PENDING","event_id":"e","secret":"x"}) == [{"status":"PENDING","event_id":"e"}]
    result=sanitize_agent_data("event status",{"id":"e","status":"DONE","secret":"x","results":[{"id":"r","event":"add","user_id":"u","data":{"memory":"m","secret":"x"}}]})
    assert result == {"id":"e","status":"DONE","results":[{"id":"r","event":"add","user_id":"u","memory":"m"}]}
