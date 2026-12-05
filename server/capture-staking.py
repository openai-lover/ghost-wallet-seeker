"""Collect a single finalized public stake reward with two independent RPC reads."""
import datetime
import hashlib
import json
import pathlib
import time
import urllib.request

RPC = "https://api.mainnet-beta.solana.com"
OUT = pathlib.Path(__file__).resolve().parent / "data/staking.json"


def rpc(method, params):
    data = json.dumps(dict(jsonrpc="2.0", id=1, method=method, params=params)).encode()
    request = urllib.request.Request(RPC, data=data, headers={"Content-Type": "application/json"})
    for attempt in range(3):
        try:
            with urllib.request.urlopen(request, timeout=20) as response:
                body = json.load(response)
            if "error" in body:
                raise ValueError(body["error"].get("message"))
            return body["result"]
        except (OSError, ValueError):
            if attempt == 2:
                raise
            time.sleep(2 ** attempt)


def collect():
    info = rpc("getEpochInfo", [{"commitment": "finalized"}])
    epoch_start = info["absoluteSlot"] - info["slotIndex"]
    epoch = info["epoch"] - 1
    slots = rpc("getBlocks", [epoch_start, epoch_start + 36, {"commitment": "finalized"}])
    for slot in slots[1:]:
        block = rpc("getBlock", [slot, {"transactionDetails": "none", "rewards": True,
                                         "maxSupportedTransactionVersion": 0, "commitment": "finalized"}])
        eligible = [r for r in block["rewards"] if r["rewardType"] == "Staking" and r["lamports"] > 0]
        if not eligible:
            continue
        reward = eligible[0]
        address = reward["pubkey"]
        check = rpc("getInflationReward", [[address], {"epoch": epoch, "commitment": "finalized"}])[0]
        if check is None or (check["amount"], check["effectiveSlot"], check["postBalance"]) != (
                reward["lamports"], slot, reward["postBalance"]):
            continue
        before = check["postBalance"] - check["amount"]
        return {
            "schemaVersion": 1, "id": f"mainnet-native-stake-epoch-{epoch}", "mode": "historical_staking_practice",
            "network": "mainnet-beta", "epoch": epoch, "effectiveSlot": slot,
            "blockHash": block["blockhash"], "publicStakeAccount": address,
            "recordedAt": datetime.datetime.fromtimestamp(block["blockTime"], datetime.timezone.utc).isoformat(),
            "retrievedAt": datetime.datetime.now(datetime.timezone.utc).isoformat(),
            "source": RPC, "blockUrl": f"https://explorer.solana.com/block/{slot}",
            "accountUrl": f"https://explorer.solana.com/address/{address}/rewards",
            "rawRewardHash": hashlib.sha256(json.dumps(check, sort_keys=True, separators=(",", ":")).encode()).hexdigest(),
            "rewardLamports": str(check["amount"]), "beforeLamports": str(before),
            "afterLamports": str(check["postBalance"]), "holdAfterLamports": str(before),
            "observation": "One finalized credit to an already-delegated public stake account. The liquid counterfactual starts at the same total account balance. Amounts include any rent reserve. No trade or price assumption.",
            "eligibleForLeague": False,
        }
    raise RuntimeError("No corroborated staking reward in this bounded range")


if __name__ == "__main__":
    result = collect()
    OUT.parent.mkdir(exist_ok=True)
    OUT.write_text(json.dumps(result, indent=2) + "\n", encoding="utf-8")
    print(result["id"], result["effectiveSlot"], result["rewardLamports"])
