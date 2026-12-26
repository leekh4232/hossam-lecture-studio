# 파이썬 리스트 첫걸음

여러 값을 한 줄로 세워 담는 상자가 **리스트**입니다. 이 문서는 마크다운 문서 보기와 판서를 연습하는 예제입니다.

## 리스트 만들기

대괄호 안에 값을 쉼표로 나누어 적습니다.

```python
allowance = [1, 2, 2, 2, 23]
print(len(allowance))   # 5
print(allowance[0])     # 1
```

> 번호는 0부터 셉니다. 첫 번째 값은 `allowance[0]`입니다.

## 자주 쓰는 함수

| 함수 | 하는 일 | 결과 |
| --- | --- | --- |
| `len(allowance)` | 개수 세기 | 5 |
| `sum(allowance)` | 모두 더하기 | 30 |
| `max(allowance)` | 가장 큰 값 | 23 |

## 평균 구하기

합계를 개수로 나누면 평균입니다.


```python
mean = sum(allowance) / len(allowance)
print(mean)             # 6.0
```

## 중앙값 구하기

1. 작은 값부터 차례로 세우기
2. 한가운데 번호 찾기
3. 그 번호의 값 꺼내기

```python
ordered = sorted(allowance)
middle = len(ordered) // 2
print(ordered[middle])  # 2
```

## 스스로 해 보기

- [ ] `[4, 1, 9]`의 평균 구하기
- [ ] `[4, 1, 9]`의 중앙값 구하기
