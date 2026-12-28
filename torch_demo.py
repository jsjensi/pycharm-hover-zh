"""在 PyCharm 中悬停查看文档即可。示例依赖 PyTorch，无需下载数据。"""

import torch
from torch import nn
from torch.nn import functional as F


def demo():
    images = torch.randn(2, 3, 8, 8)
    conv = nn.Conv2d(3, 4, kernel_size=3, padding=1)
    features = conv(images)
    vectors = torch.flatten(features, start_dim=1)
    unit_vectors = F.normalize(vectors, dim=1)
    similarities = torch.matmul(unit_vectors, unit_vectors.T)
    best = torch.topk(similarities, k=1, dim=1)
    torch.testing.assert_close(similarities.diag(), torch.ones(2))
    return best.indices


if __name__ == "__main__":
    print(demo())
