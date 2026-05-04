#!/usr/bin/env python3
"""
Test script for Edge Gallery OpenAI-compatible HTTP API

Usage:
    python test_api.py <phone_ip> [model_name]

Example:
    python test_api.py 192.168.1.100 gemma-2b
"""

import sys
import json
import urllib.request
import urllib.error


def test_models_endpoint(base_url: str):
    """Test GET /v1/models"""
    print("=" * 50)
    print("Testing GET /v1/models")
    print("=" * 50)
    
    try:
        req = urllib.request.Request(f"{base_url}/v1/models")
        with urllib.request.urlopen(req, timeout=10) as response:
            data = json.loads(response.read().decode())
            print(f"Status: {response.status}")
            print(f"Models found: {len(data.get('data', []))}")
            for model in data.get('data', []):
                print(f"  - {model['id']}")
            return True
    except Exception as e:
        print(f"Error: {e}")
        return False


def test_chat_completion_non_streaming(base_url: str, model: str):
    """Test POST /v1/chat/completions (non-streaming)"""
    print("\n" + "=" * 50)
    print("Testing POST /v1/chat/completions (non-streaming)")
    print("=" * 50)
    
    payload = {
        "model": model,
        "messages": [
            {"role": "system", "content": "You are a helpful assistant."},
            {"role": "user", "content": "Say 'Hello from Edge Gallery API' and nothing else."}
        ],
        "stream": False
    }
    
    try:
        req = urllib.request.Request(
            f"{base_url}/v1/chat/completions",
            data=json.dumps(payload).encode(),
            headers={"Content-Type": "application/json"},
            method="POST"
        )
        with urllib.request.urlopen(req, timeout=120) as response:
            data = json.loads(response.read().decode())
            print(f"Status: {response.status}")
            print(f"Response ID: {data.get('id')}")
            print(f"Model: {data.get('model')}")
            content = data.get('choices', [{}])[0].get('message', {}).get('content', '')
            print(f"Content: {content[:200]}...")
            return True
    except Exception as e:
        print(f"Error: {e}")
        return False


def test_chat_completion_streaming(base_url: str, model: str):
    """Test POST /v1/chat/completions (streaming)"""
    print("\n" + "=" * 50)
    print("Testing POST /v1/chat/completions (streaming)")
    print("=" * 50)
    
    payload = {
        "model": model,
        "messages": [
            {"role": "user", "content": "Count from 1 to 3"}
        ],
        "stream": True
    }
    
    try:
        req = urllib.request.Request(
            f"{base_url}/v1/chat/completions",
            data=json.dumps(payload).encode(),
            headers={"Content-Type": "application/json"},
            method="POST"
        )
        
        print("Streaming response:")
        collected_tokens = []
        
        with urllib.request.urlopen(req, timeout=120) as response:
            print(f"Status: {response.status}")
            
            # Read SSE stream
            for line in response:
                line = line.decode().strip()
                if line.startswith("data: "):
                    data_str = line[6:]  # Remove "data: " prefix
                    
                    if data_str == "[DONE]":
                        print("\n[DONE]")
                        break
                    
                    try:
                        data = json.loads(data_str)
                        delta = data.get('choices', [{}])[0].get('delta', {})
                        content = delta.get('content', '')
                        if content:
                            collected_tokens.append(content)
                            print(content, end='', flush=True)
                    except json.JSONDecodeError:
                        continue
        
        print(f"\nTotal tokens received: {len(collected_tokens)}")
        return True
    except Exception as e:
        print(f"Error: {e}")
        return False


def main():
    if len(sys.argv) < 2:
        print(__doc__)
        sys.exit(1)
    
    phone_ip = sys.argv[1]
    model = sys.argv[2] if len(sys.argv) > 2 else "default"
    base_url = f"http://{phone_ip}:8080"
    
    print(f"Testing Edge Gallery API at {base_url}")
    print(f"Using model: {model}")
    
    # Run tests
    results = []
    
    results.append(("Models Endpoint", test_models_endpoint(base_url)))
    results.append(("Chat Completion (Non-streaming)", 
                   test_chat_completion_non_streaming(base_url, model)))
    results.append(("Chat Completion (Streaming)", 
                   test_chat_completion_streaming(base_url, model)))
    
    # Summary
    print("\n" + "=" * 50)
    print("Test Summary")
    print("=" * 50)
    for name, passed in results:
        status = "✅ PASS" if passed else "❌ FAIL"
        print(f"{status}: {name}")
    
    all_passed = all(r[1] for r in results)
    sys.exit(0 if all_passed else 1)


if __name__ == "__main__":
    main()
