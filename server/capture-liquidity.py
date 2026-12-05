"""Record one thin-pool practice counterexample and the response to one exit quote."""
import datetime
import decimal
import hashlib
import json
import pathlib
import re
import urllib.error
import urllib.parse
import urllib.request

ROOT = "https://api.geckoterminal.com/api/v2"
USDC = "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v"
SOL = "So11111111111111111111111111111111111111112"
D = decimal.Decimal


def fetch(url):
    stamp = lambda: datetime.datetime.now(datetime.timezone.utc).isoformat()
    start = stamp()
    req = urllib.request.Request(url, headers={"Accept": "application/json", "User-Agent": "GhostWalletPractice/0.1"})
    try:
        response = urllib.request.urlopen(req, timeout=15)
    except urllib.error.HTTPError as error:
        response = error
    with response as res:
        raw = res.read()
        info = {"url": url, "requestedAt": start, "receivedAt": stamp(), "http": res.status,
                "sha256": hashlib.sha256(raw).hexdigest()}
    return info, json.loads(raw)


def collect():
    source, data = fetch(ROOT + "/networks/solana/new_pools?page=1&include=base_token")
    decimals = {v["id"]: v["attributes"]["decimals"] for v in data.get("included", []) if v["type"] == "token"}
    candidates = []
    for row in data["data"]:
        attrs, base = row["attributes"], row["relationships"]["base_token"]["data"]["id"]
        mint = base.removeprefix("solana_")
        reserve = D(attrs.get("reserve_in_usd") or "0")
        px = D(attrs.get("base_token_price_usd") or "0")
        if mint not in (SOL, USDC) and re.fullmatch(r"[1-9A-HJ-NP-Za-km-z]{32,44}",mint) and base in decimals and 0 < px and 0 < reserve < 10000:
            candidates.append((reserve,px,mint,decimals[base],attrs["address"]))
    if not candidates:
        raise RuntimeError("No eligible thin pool on this page. Retry with a later observation.")
    reserve, price, mint, places, pool = min(candidates)
    atoms = int(D(20) / price * D(10) ** places)
    if not 0 < atoms < 2**64:
        raise ValueError("Exit size is outside supported token units")
    params = urllib.parse.urlencode(dict(inputMint=mint, outputMint=USDC, amount=str(atoms)))
    evidence, quote = fetch("https://api.jup.ag/swap/v2/order?" + params)
    out = quote.get("outAmount", "")
    good = (evidence["http"] == 200 and quote.get("inputMint") == mint and quote.get("inAmount") == str(atoms)
            and quote.get("outputMint") == USDC and str(out).isdigit() and int(out)>0 and bool(quote.get("routePlan")))
    # A quota error is a provider outage, and provides no evidence of missing liquidity.
    no_route = str(quote.get("errorCode", "")) in ("COULD_NOT_FIND_ANY_ROUTE","TOKEN_NOT_TRADABLE","NO_ROUTES_FOUND")
    return dict(id="thin-pool-observation-v1", mode="Historical liquidity practice", pool=pool, mint=mint,
                poolUrl="https://www.geckoterminal.com/solana/pools/"+pool, poolReserveUsd=str(reserve),
                mockUnits=str(atoms), decimals=places, markUsd=str(D(atoms)*price/D(10)**places),
                quoteUsdcMicros=str(out) if good else None,
                exitStatus="historical_quote" if good else "no_route" if no_route else "unconfirmed",
                providerCode=str(quote.get("errorCode", ""))[:80], observedAt=evidence["receivedAt"],
                marketEvidence=source, quoteEvidence=evidence, retainedUnits=str(atoms), eligibleForLeague=False)


if __name__ == "__main__":
    result = collect()
    out = pathlib.Path(__file__).resolve().parent / "data/liquidity.json"
    out.write_text(json.dumps(result, indent=2)+"\n", encoding="utf-8")
    print(result["exitStatus"],result["poolReserveUsd"],result["quoteUsdcMicros"])
