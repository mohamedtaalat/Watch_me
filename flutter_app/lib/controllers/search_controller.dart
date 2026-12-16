import 'package:flutter/material.dart';
import 'package:get/get.dart';

import '../models/movie.dart';
import '../services/omdb_service.dart';

enum SearchStatus { idle, loading, success, empty, error }

/// Named MovieSearchController to avoid clashing with Flutter's SearchController.
class MovieSearchController extends GetxController {
  final OmdbService _service = OmdbService();

  final TextEditingController textController = TextEditingController();

  final status = SearchStatus.idle.obs;
  final movies = <MovieSummary>[].obs;
  final message = ''.obs;
  final inputError = RxnString();

  int _requestId = 0; // ignore stale responses if the user searches again

  void search() {
    final query = textController.text.trim();
    if (query.isEmpty) {
      inputError.value = 'Enter a movie name';
      return;
    }
    inputError.value = null;
    _runSearch(query);
  }

  Future<void> _runSearch(String query) async {
    final id = ++_requestId;
    status.value = SearchStatus.loading;

    try {
      final result = await _service.searchMovies(query);
      if (id != _requestId) return;

      if (result.isEmpty) {
        message.value = 'No movies found for "$query"';
        status.value = SearchStatus.empty;
      } else {
        movies.assignAll(result);
        status.value = SearchStatus.success;
      }
    } on OmdbException catch (e) {
      if (id != _requestId) return;
      message.value = e.message;
      status.value = SearchStatus.error;
    } catch (_) {
      if (id != _requestId) return;
      message.value = 'Something went wrong';
      status.value = SearchStatus.error;
    }
  }

  @override
  void onClose() {
    textController.dispose();
    super.onClose();
  }
}
