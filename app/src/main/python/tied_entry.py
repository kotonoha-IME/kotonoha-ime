"""B-only namespacing and artifact binding; the existing engine owns all conversion logic."""
from pathlib import Path
import hashlib,json
import base_entry

PROFILES={'Standard-B':'Standard','E1_opt-B':'E1_opt','E3p_opt-B':'E3p_opt'}
MODEL_DIR='runtime/model/q4'
B_WEIGHT_SHA256='3de7cd38de208000ffa0f36052bca21d208400f65bc4e4f4f213ffa628c0f891'
B_CONFIG_SHA256='e915cb2276487264b4d820ef622abf68cdcd96087cf323c88f386a9aba360eef'  # Hash of the distributed inference configuration.

def _sha(path):
 h=hashlib.sha256()
 with path.open('rb') as f:
  for data in iter(lambda:f.read(1<<20),b''):h.update(data)
 return h.hexdigest()

def create_engine(profile,root,bridge,intra_threads=2):
 if profile not in PROFILES:raise ValueError('Unsupported B profile: '+str(profile))
 folder=Path(root).resolve(strict=True)/MODEL_DIR
 cfg=json.loads((folder/'model.json').read_bytes())
 if cfg.get('input_vocab')!=cfg['vocab']:raise ValueError('B input/output alias missing')
 if (folder/'embedding.bin').exists():raise ValueError('Obsolete independent input lookup present')
 if _sha(folder/'weights.bin')!=B_WEIGHT_SHA256:raise ValueError('B weight identity mismatch')
 if _sha(folder/'model.json')!=B_CONFIG_SHA256:raise ValueError('B config identity mismatch')
 return base_entry.create_engine(PROFILES[profile],root,bridge,intra_threads=int(intra_threads))
