#!/usr/bin/env python3
"""QLoRA fine-tuning for ORION's compact Qwen Instruct model."""
import argparse
import json
from pathlib import Path

import torch
from datasets import Dataset
from peft import LoraConfig, get_peft_model, prepare_model_for_kbit_training
from transformers import AutoModelForCausalLM, AutoTokenizer, BitsAndBytesConfig, DataCollatorForSeq2Seq, Trainer, TrainingArguments

DEFAULT_BASE = "Qwen/Qwen2.5-0.5B-Instruct"


def read_jsonl(path):
    rows = []
    for line_no, raw in enumerate(path.read_text(encoding="utf-8").splitlines(), 1):
        if not raw.strip():
            continue
        try:
            item = json.loads(raw)
        except json.JSONDecodeError as exc:
            raise ValueError(f"Ligne {line_no}: JSON invalide: {exc}") from exc
        messages = item.get("messages")
        if not isinstance(messages, list) or len(messages) < 2:
            raise ValueError(f"Ligne {line_no}: messages incomplets.")
        if messages[-1].get("role") != "assistant" or not str(messages[-1].get("content", "")).strip():
            raise ValueError(f"Ligne {line_no}: la dernière réponse doit être assistant et non vide.")
        if not any(m.get("role") == "user" and str(m.get("content", "")).strip() for m in messages):
            raise ValueError(f"Ligne {line_no}: aucun message utilisateur.")
        for message in messages:
            if message.get("role") not in {"system", "user", "assistant"} or not str(message.get("content", "")).strip():
                raise ValueError(f"Ligne {line_no}: rôle ou contenu invalide.")
        rows.append(messages)
    if len(rows) < 10:
        raise ValueError("Corpus trop petit : au moins 10 exemples vérifiés sont requis pour un essai technique.")
    return rows


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--base", default=DEFAULT_BASE)
    parser.add_argument("--dataset", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--epochs", type=float, default=2.0)
    parser.add_argument("--max-length", type=int, default=1024)
    parser.add_argument("--batch-size", type=int, default=1)
    parser.add_argument("--gradient-accumulation", type=int, default=8)
    parser.add_argument("--learning-rate", type=float, default=1e-4)
    args = parser.parse_args()
    if not torch.cuda.is_available():
        raise RuntimeError("GPU CUDA absent : utiliser un poste Linux GPU adapté, pas le téléphone Android.")
    if not 128 <= args.max_length <= 4096:
        raise ValueError("--max-length doit être entre 128 et 4096.")

    rows = read_jsonl(args.dataset)
    tokenizer = AutoTokenizer.from_pretrained(args.base, use_fast=True)
    if tokenizer.pad_token is None:
        tokenizer.pad_token = tokenizer.eos_token

    def encode(messages):
        prompt = tokenizer.apply_chat_template(messages[:-1], tokenize=False, add_generation_prompt=True)
        full = tokenizer.apply_chat_template(messages, tokenize=False, add_generation_prompt=False)
        prompt_ids = tokenizer(prompt, add_special_tokens=False)["input_ids"]
        full_ids = tokenizer(full, add_special_tokens=False, truncation=True, max_length=args.max_length)["input_ids"]
        if full_ids[:min(len(prompt_ids), len(full_ids))] != prompt_ids[:min(len(prompt_ids), len(full_ids))]:
            raise ValueError("Le format du préfixe prompt ne correspond pas au tokenizer.")
        prompt_len = min(len(prompt_ids), len(full_ids))
        labels = [-100] * prompt_len + full_ids[prompt_len:]
        if not any(token != -100 for token in labels):
            raise ValueError("Réponse assistant tronquée ; augmenter max-length ou raccourcir l'exemple.")
        return {"input_ids": full_ids, "attention_mask": [1] * len(full_ids), "labels": labels}

    dataset = Dataset.from_dict({"messages": rows}).map(lambda row: encode(row["messages"]), remove_columns=["messages"])
    quant = BitsAndBytesConfig(load_in_4bit=True, bnb_4bit_quant_type="nf4", bnb_4bit_compute_dtype=torch.float16, bnb_4bit_use_double_quant=True)
    model = AutoModelForCausalLM.from_pretrained(args.base, quantization_config=quant, device_map="auto", torch_dtype=torch.float16)
    model.config.use_cache = False
    model = prepare_model_for_kbit_training(model)
    model = get_peft_model(model, LoraConfig(
        r=16, lora_alpha=32, lora_dropout=0.05, bias="none", task_type="CAUSAL_LM",
        target_modules=["q_proj", "k_proj", "v_proj", "o_proj", "gate_proj", "up_proj", "down_proj"],
    ))
    model.print_trainable_parameters()
    output = args.output.resolve()
    output.mkdir(parents=True, exist_ok=True)
    training_args = TrainingArguments(
        output_dir=str(output / "checkpoints"), num_train_epochs=args.epochs,
        per_device_train_batch_size=args.batch_size,
        gradient_accumulation_steps=args.gradient_accumulation,
        learning_rate=args.learning_rate, fp16=True, optim="paged_adamw_8bit",
        logging_steps=5, save_strategy="epoch", report_to="none",
        gradient_checkpointing=True, remove_unused_columns=False,
    )
    trainer = Trainer(
        model=model, args=training_args, train_dataset=dataset,
        data_collator=DataCollatorForSeq2Seq(tokenizer=tokenizer, model=model, padding=True, label_pad_token_id=-100),
    )
    result = trainer.train()
    adapter = output / "adapter"
    model.save_pretrained(adapter)
    tokenizer.save_pretrained(adapter)
    (output / "training_metrics.json").write_text(json.dumps(result.metrics, ensure_ascii=False, indent=2), encoding="utf-8")
    print(f"Adaptateur LoRA enregistré : {adapter}")


if __name__ == "__main__":
    main()
