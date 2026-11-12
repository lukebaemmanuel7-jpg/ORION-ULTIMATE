#!/usr/bin/env python3
"""Merge a validated LoRA adapter into its original Hugging Face base model."""
import argparse
from pathlib import Path
import torch
from peft import PeftModel
from transformers import AutoModelForCausalLM, AutoTokenizer


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--base", default="Qwen/Qwen2.5-0.5B-Instruct")
    parser.add_argument("--adapter", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    tokenizer = AutoTokenizer.from_pretrained(args.adapter, use_fast=True)
    base = AutoModelForCausalLM.from_pretrained(args.base, torch_dtype=torch.float32, low_cpu_mem_usage=True, device_map="cpu")
    tuned = PeftModel.from_pretrained(base, args.adapter)
    merged = tuned.merge_and_unload()
    args.output.mkdir(parents=True, exist_ok=True)
    merged.save_pretrained(args.output, safe_serialization=True, max_shard_size="1GB")
    tokenizer.save_pretrained(args.output)
    print(f"Modèle fusionné : {args.output}")


if __name__ == "__main__":
    main()
